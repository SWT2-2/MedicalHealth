package com.neusoft.cloudclinic.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import io.jsonwebtoken.Claims;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * Contract tests for the seven internal downstream clients: every call must carry a per-target
 * ServiceToken with the right scope, the propagated trace id, the {@code X-Actor-*} envelope headers
 * and (for writes) the explicit derived {@code Idempotency-Key}.
 */
class AiDownstreamClientHeaderPropagationTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final InternalActorEnvelope doctorActor =
            new InternalActorEnvelope(20L, "DOCTOR", 77L, null, 100L, 77L, "default");
    private final InternalActorEnvelope patientActor =
            new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null, "default");

    private ServiceTokenProvider tokenProvider;
    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("ai-downstream-client-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        builder = RestClient.builder().baseUrl("http://downstream");
        server = MockRestServiceServer.bindTo(builder).build();
    }

    @Test
    void catalogClientPropagatesCatalogReadScopeWithoutActorHeaders() {
        AiCatalogClient client = new AiCatalogClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/catalog/medicines/search?keyword=amoxicillin")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(this::assertNoActorHeaders)
                .andExpect(request -> assertScope(request, "catalog-service", "catalog.read", "trace-cat-1"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":[
                          {"id":1,"medicineCode":"M001","genericName":"阿莫西林胶囊","tradeName":"阿莫西林",
                           "specification":"0.25g*24","dosageForm":"胶囊","unit":"粒","price":12.5,
                           "status":"ENABLED","stockUnit":"盒"}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        List<AiCatalogClient.Medicine> medicines = client.searchMedicines("amoxicillin", null, 5, "trace-cat-1");

        assertThat(medicines).hasSize(1);
        assertThat(medicines.get(0).genericName()).isEqualTo("阿莫西林胶囊");
        assertThat(medicines.get(0).price()).isEqualByComparingTo(new BigDecimal("12.5"));
    }

    @Test
    void catalogClientQueriesAvailableSchedules() {
        AiCatalogClient client = new AiCatalogClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/catalog/schedules/available"
                + "?departmentId=2&startDate=2026-12-20")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "catalog-service", "catalog.read", "trace-cat-2"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":[
                          {"scheduleId":3001,"doctorProfileId":30,"staffId":33,"doctorName":"李医生",
                           "departmentId":2,"departmentName":"内科","scheduleDate":"2026-12-20",
                           "timeSlot":"MORNING","totalQuota":20,"remainingQuota":19,
                           "registrationFee":15.00,"status":"AVAILABLE","version":1}
                        ]}
                        """, MediaType.APPLICATION_JSON));

        List<AiCatalogClient.AvailableSchedule> schedules = client.findAvailableSchedules(2L, null,
                LocalDate.of(2026, 12, 20), null, "trace-cat-2");

        assertThat(schedules).hasSize(1);
        assertThat(schedules.get(0).scheduleId()).isEqualTo(3001L);
        assertThat(schedules.get(0).timeSlot()).isEqualTo("MORNING");
    }

    @Test
    void patientClientPropagatesActorHeadersForSummary() {
        AiPatientClient client = new AiPatientClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/patient/100/summary")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "patient-service", "patient.summary.read",
                        "trace-pat-1"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"patientId":100,"patientNo":"P001","realName":"张三",
                         "phone":"13800000001","allergyHistory":"青霉素过敏","pastMedicalHistory":"高血压 5 年"}}
                        """, MediaType.APPLICATION_JSON));

        AiPatientClient.PatientSummary summary = client.getPatientSummary(100L, doctorActor, "trace-pat-1");

        assertThat(summary.realName()).isEqualTo("张三");
        assertThat(summary.allergyHistory()).isEqualTo("青霉素过敏");
    }

    @Test
    void patientClientValidatesBindableAndRecordsAiTurnWithIdempotencyKey() {
        AiPatientClient client = new AiPatientClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/validate-bindable?patientId=100")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "patient-service", "patient.summary.read",
                        "trace-pat-2"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"sessionId":501,"patientId":100,"bindable":true,
                         "reason":null,"registrationId":null,"status":"TRIAGE_READY"}}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/api/internal/patient/pre-consultations/ai-turn")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertScope(request, "patient-service", "patient.preconsultation.write",
                        "trace-pat-2"))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-1:triage:turn"))
                .andExpect(request -> assertActorHeaders(request, patientActor))
                .andExpect(content().json("""
                        {"actor":{"accountId":10,"role":"PATIENT","patientId":100,"targetPatientId":100},
                         "sessionId":501,"userMessage":"咳嗽三天","assistantMessage":"建议呼吸内科就诊"}
                        """, false))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"sessionId":501,"sessionNo":"PCS001","patientId":100,
                         "status":"TRIAGE_READY","conversationSummary":"分诊摘要","messages":[]}}
                        """, MediaType.APPLICATION_JSON));

        AiPatientClient.PreConsultationBindableCheck check = client.validatePreConsultationBindable(501L, 100L,
                "trace-pat-2");
        assertThat(check.bindable()).isTrue();

        AiPatientClient.AiAgentTurn turn = client.recordAiAgentTurn(
                new AiPatientClient.AiAgentTurnRequest(patientActor, 501L, null, null, null, null,
                        "咳嗽三天", "建议呼吸内科就诊", null, null, null, null, null),
                "agent:pa-1:triage:turn", "trace-pat-2");
        assertThat(turn.sessionId()).isEqualTo(501L);
    }

    @Test
    void writeWithoutIdempotencyKeyFailsBeforeAnyHttpRequest() {
        AiPatientClient client = new AiPatientClient(builder.build(), tokenProvider, objectMapper);

        assertThatThrownBy(() -> client.recordAiAgentTurn(
                new AiPatientClient.AiAgentTurnRequest(patientActor, null, null, null, null, null,
                        null, null, null, null, null, null, null), null, "trace-pat-3"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        server.verify();
    }

    @Test
    void outpatientClientPropagatesClinicalReadScopeAndActor() {
        AiOutpatientClient client = new AiOutpatientClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/outpatient/visit-cases/5001/clinical-bundle")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "outpatient-service", "outpatient.clinical.read",
                        "trace-out-1"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"visitCaseId":5001,"patientId":100,"patientName":"张三",
                         "doctorStaffId":77,"departmentId":2,"status":"IN_CONSULTATION",
                         "initialConsultation":{"chiefComplaint":"咳嗽三天","presentIllness":"干咳",
                          "physicalExam":"咽部充血"},
                         "diagnoses":[{"diagnosisCode":"J06.9","diagnosisName":"急性上呼吸道感染",
                          "primaryDiagnosis":true}],
                         "medicalOrders":[{"orderType":"MEDICINE","itemName":"阿莫西林胶囊","quantity":2,
                          "instructions":"口服"}]}}
                        """, MediaType.APPLICATION_JSON));

        AiOutpatientClient.ClinicalBundle bundle = client.getVisitClinicalBundle(5001L, doctorActor,
                "trace-out-1");

        assertThat(bundle.patientId()).isEqualTo(100L);
        assertThat(bundle.diagnoses()).hasSize(1);
        assertThat(bundle.diagnoses().get(0).diagnosisCode()).isEqualTo("J06.9");
    }

    @Test
    void medicalTechClientPropagatesResultReadScope() {
        AiMedicalTechClient client = new AiMedicalTechClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/medical-tech/visit-cases/5001/final-results")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "medical-tech-service", "medical-tech.result.read",
                        "trace-mt-1"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":[{"taskId":900,"taskNo":"MT001","itemName":"血常规",
                         "taskType":"LAB_TEST","resultContent":"WBC 6.1","conclusion":"未见异常",
                         "confirmedAt":"2026-12-18T10:00:00"}]}
                        """, MediaType.APPLICATION_JSON));

        List<AiMedicalTechClient.VisitFinalResult> results = client.getVisitFinalResults(5001L, doctorActor,
                "trace-mt-1");

        assertThat(results).hasSize(1);
        assertThat(results.get(0).taskType()).isEqualTo("LAB_TEST");
    }

    @Test
    void registrationClientPostsAiCreateWithDerivedIdempotencyKey() {
        AiRegistrationClient client = new AiRegistrationClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/registration/ai-create")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertScope(request, "registration-service", "registration.ai.create",
                        "trace-reg-1"))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-1:reg"))
                .andExpect(request -> assertActorHeaders(request, patientActor))
                .andExpect(content().json("""
                        {"actor":{"role":"PATIENT","patientId":100,"targetPatientId":100},
                         "scheduleId":3001,"preConsultationSessionId":501}
                        """, false))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"registrationId":900,"registrationNo":"REG900",
                         "status":"WAITING_PAYMENT","registrationFee":15.00,"chargeBillId":7001}}
                        """, MediaType.APPLICATION_JSON));

        AiRegistrationClient.AiRegistration registration = client.createRegistration(
                new AiRegistrationClient.AiCreateRegistrationRequest(patientActor, 3001L, 501L),
                "agent:pa-1:reg", "trace-reg-1");

        assertThat(registration.registrationId()).isEqualTo(900L);
        assertThat(registration.registrationNo()).isEqualTo("REG900");
        assertThat(registration.status()).isEqualTo("WAITING_PAYMENT");
        assertThat(registration.chargeBillId()).isEqualTo(7001L);
    }

    @Test
    void prescriptionClientUsesSeparateScopesPerStep() {
        AiPrescriptionClient client = new AiPrescriptionClient(builder.build(), tokenProvider, objectMapper);

        server.expect(requestTo(containsString("/api/internal/prescription/by-visit/5001")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "prescription-service", "prescription.read",
                        "trace-rx-1"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":[{"id":1500,"prescriptionNo":"RX1500","status":"DRAFT",
                         "totalAmount":25.0,"items":[]}]}
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("/api/internal/prescription/ai-save-draft")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertScope(request, "prescription-service", "prescription.ai.save",
                        "trace-rx-1"))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-2:rx:draft"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"prescriptionId":1500,"prescriptionNo":"RX1500",
                         "version":0,"status":"DRAFT"}}
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("/api/internal/prescription/ai-save-review")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-2:rx:review"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"id":3300,"prescriptionId":1500,"prescriptionVersion":0,
                         "reviewStatus":"READY_FOR_CONFIRM","riskLevel":"HIGH"}}
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("/api/internal/prescription/ai-confirm")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-2:rx:confirm"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"id":1500,"prescriptionNo":"RX1500","status":"CONFIRMED",
                         "chargeBillId":8801}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getPrescriptionsByVisit(5001L, doctorActor, "trace-rx-1")).hasSize(1);
        AiPrescriptionClient.DraftResult draft = client.saveDraft(
                new AiPrescriptionClient.AiSaveDraftRequest(doctorActor, 5001L, null, "上呼吸道感染", null,
                        List.of(new AiPrescriptionClient.DraftItem(1L, "阿莫西林胶囊", "0.5g", "口服", "每日三次",
                                3, 2, new BigDecimal("0.01"), null))),
                "agent:pa-2:rx:draft", "trace-rx-1");
        assertThat(draft.status()).isEqualTo("DRAFT");

        AiPrescriptionClient.ReviewView review = client.saveReview(
                new AiPrescriptionClient.AiSaveReviewRequest(doctorActor, 1500L, 0L, "AIR-7001", "HIGH",
                        "LOW", false, "建议按说明书使用", "未发现相互作用", "{\"summary\":\"ok\"}"),
                "agent:pa-2:rx:review", "trace-rx-1");
        assertThat(review.riskLevel()).isEqualTo("HIGH");

        AiPrescriptionClient.PrescriptionView confirmed = client.confirm(
                new AiPrescriptionClient.AiConfirmRequest(doctorActor, 1500L, 3300L, "已与患者沟通风险并获知情同意"),
                "agent:pa-2:rx:confirm", "trace-rx-1");
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
    }

    @Test
    void medicalRecordClientPropagatesArchiveScopeAndActor() {
        AiMedicalRecordClient client = new AiMedicalRecordClient(builder.build(), tokenProvider, objectMapper);

        server.expect(requestTo(containsString("/archive-readiness-preview")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(request -> assertScope(request, "medical-record-service",
                        "medical-record.ai.archive", "trace-mr-1"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"visitCaseId":5001,"recordConfirmed":true,"recordId":6001,
                         "recordNo":"MR6001","recordStatus":"CONFIRMED","recordVersion":0,"externalBlocking":
                         [{"severity":"BLOCKING","code":"UNPAID","message":"未支付费用"}],"warnings":[]}}
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("/api/internal/medical-record/ai-save-and-archive")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertScope(request, "medical-record-service",
                        "medical-record.ai.archive", "trace-mr-1"))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                        .isEqualTo("agent:pa-3:emr"))
                .andExpect(request -> assertActorHeaders(request, doctorActor))
                .andExpect(content().json("""
                        {"actor":{"role":"DOCTOR","staffId":77},
                         "visitCaseId":5001,
                         "operation":"ARCHIVE_EXISTING","expectedRecordId":6001,"expectedVersion":0}
                        """, false))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"status":"ARCHIVED","visitCaseId":5001,"recordId":6001,
                         "recordNo":"MR6001","archiveId":9101,"archiveNo":"CA9101","blocking":[],
                         "warnings":[],"savedNow":false,"recordVersion":1}}
                        """, MediaType.APPLICATION_JSON));

        AiMedicalRecordClient.ArchiveReadinessPreview preview = client.previewArchiveReadiness(5001L,
                doctorActor, "trace-mr-1");
        assertThat(preview.recordConfirmed()).isTrue();
        assertThat(preview.recordVersion()).isZero();
        assertThat(preview.externalBlocking()).hasSize(1);

        AiMedicalRecordClient.SaveAndArchiveResult result = client.saveAndArchive(
                new AiMedicalRecordClient.AiSaveAndArchiveRequest(doctorActor, 5001L, null,
                        "ARCHIVE_EXISTING", preview.recordId(), preview.recordVersion()),
                "agent:pa-3:emr", "trace-mr-1");
        assertThat(result.status()).isEqualTo("ARCHIVED");
        assertThat(result.recordVersion()).isEqualTo(1L);
        assertThat(result.savedNow()).isFalse();
    }

    @Test
    void downstreamHttpFailureIsMappedToDownstreamUnavailable() {
        AiCatalogClient client = new AiCatalogClient(builder.build(), tokenProvider, objectMapper);
        server.expect(requestTo(containsString("/api/internal/catalog/medicines/search")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.searchMedicines("amoxicillin", null, 5, "trace-cat-3"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE))
                .hasMessageContaining("HTTP 403");
    }

    private void assertScope(org.springframework.http.client.ClientHttpRequest request, String expectedAudience,
            String expectedScope, String expectedTraceId) {
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        assertThat(authorization).startsWith("Bearer ");
        Claims claims = tokenProvider.parseAndValidate(authorization.substring("Bearer ".length()),
                expectedAudience).getPayload();
        assertThat(claims.get("scope", String.class)).isEqualTo(expectedScope);
        assertThat(claims.get("traceId", String.class)).isEqualTo(expectedTraceId);
        assertThat(request.getHeaders().getFirst("X-Trace-Id")).isEqualTo(expectedTraceId);
    }

    private void assertActorHeaders(org.springframework.http.client.ClientHttpRequest request,
            InternalActorEnvelope actor) {
        assertThat(request.getHeaders().getFirst("X-Actor-Account-Id"))
                .isEqualTo(actor.accountId() == null ? null : String.valueOf(actor.accountId()));
        assertThat(request.getHeaders().getFirst("X-Actor-Role")).isEqualTo(actor.role());
        assertThat(request.getHeaders().getFirst("X-Actor-Staff-Id"))
                .isEqualTo(actor.staffId() == null ? null : String.valueOf(actor.staffId()));
        assertThat(request.getHeaders().getFirst("X-Actor-Patient-Id"))
                .isEqualTo(actor.patientId() == null ? null : String.valueOf(actor.patientId()));
        assertThat(request.getHeaders().getFirst("X-Actor-Target-Patient-Id"))
                .isEqualTo(actor.targetPatientId() == null ? null : String.valueOf(actor.targetPatientId()));
        assertThat(request.getHeaders().getFirst("X-Actor-Target-Doctor-Staff-Id"))
                .isEqualTo(actor.targetDoctorStaffId() == null ? null
                        : String.valueOf(actor.targetDoctorStaffId()));
        assertThat(request.getHeaders().getFirst("X-Actor-Tenant-Id")).isEqualTo(actor.tenantId());
    }

    private void assertNoActorHeaders(org.springframework.http.client.ClientHttpRequest request) {
        assertThat(request.getHeaders().keySet()).noneMatch(name -> name.startsWith("X-Actor-"));
    }
}

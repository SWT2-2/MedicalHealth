package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphService;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.dto.ClinicalGraphPreviewRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Conflict;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Edge;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.IcdCandidate;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse.Node;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MedicalRecordClinicalGraphAccessTest {

    private static final Long RECORD_ID = 42L;
    private static final Long DOCTOR_STAFF_ID = 60L;
    private static final Long PATIENT_ID = 100L;

    private final MedicalRecordDraftRepository draftRepository = mock(MedicalRecordDraftRepository.class);
    private final MedicalRecordRepository recordRepository = mock(MedicalRecordRepository.class);
    private final CaseArchiveRepository archiveRepository = mock(CaseArchiveRepository.class);
    private final CaseArchiveReadinessRepository readinessRepository = mock(CaseArchiveReadinessRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final MedicalRecordOutboxEventPublisher outboxEventPublisher = mock(MedicalRecordOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private MedicalRecordApplicationService service;

    @BeforeEach
    void setUp() {
        service = new MedicalRecordApplicationService(draftRepository, recordRepository, archiveRepository,
                readinessRepository, inboxEventRepository, outboxEventPublisher, idempotencyService,
                objectMapper, aiSceneClient, notificationPublishClient, outpatientServiceClient);
        when(recordRepository.findById(RECORD_ID)).thenReturn(Optional.of(record()));
    }

    @AfterEach
    void noExternalCallsHappen() {
        verifyNoInteractions(aiSceneClient, outpatientServiceClient);
    }

    @Test
    void anonymousCallerIsRejectedOnBothEndpoints() {
        assertError(() -> service.clinicalGraph(null, RECORD_ID), ErrorCode.AUTH_REQUIRED);
        assertError(() -> service.previewClinicalGraph(null, previewRequest()), ErrorCode.AUTH_REQUIRED);
        assertThatThrownBy(() -> service.clinicalGraph(
                new CurrentUserInfo(1L, null, Set.of(), null, null, null, null, "default", 0L, 0L), RECORD_ID))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void patientAndNonDoctorRolesCannotPreviewDraftGraph() {
        BusinessException patientPreviewError = errorOf(
                () -> service.previewClinicalGraph(patient(PATIENT_ID), previewRequest()));
        assertThat(patientPreviewError.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        System.out.println("[clinical-graph forbidden] status="
                + patientPreviewError.getErrorCode().httpStatus().value()
                + " code=" + patientPreviewError.getErrorCode().code()
                + " message=" + patientPreviewError.getMessage());
        assertError(() -> service.previewClinicalGraph(
                new CurrentUserInfo(5L, "PHARMACIST", Set.of("PHARMACIST"), null, 7L, 3L, 9L,
                        "default", 0L, 0L), previewRequest()), ErrorCode.FORBIDDEN);
        assertError(() -> service.previewClinicalGraph(
                new CurrentUserInfo(6L, "CASHIER", Set.of("CASHIER"), null, 8L, 3L, 9L,
                        "default", 0L, 0L), previewRequest()), ErrorCode.FORBIDDEN);
    }

    @Test
    void patientReadingOwnRecordGetsSanitizedWhitelistResponse() throws Exception {
        MedicalRecordClinicalGraphResponse response = service.clinicalGraph(patient(PATIENT_ID), RECORD_ID);

        assertThat(response.source()).isEqualTo("SAVED_RECORD");
        assertThat(response.recordId()).isEqualTo(RECORD_ID);
        assertThat(response.recordNo()).isEqualTo("MR-TEST-42");
        assertThat(response.nodes()).allMatch(node ->
                !node.uncertain() && Set.of("SYMPTOM", "FINDING", "DIAGNOSIS", "ICD10", "ADVICE")
                        .contains(node.type()));
        assertThat(response.edges()).allMatch(edge ->
                !edge.conflict() && Set.of("SUPPORTS", "CODED_AS", "TREATED_BY").contains(edge.type()));
        assertThat(response.icdCandidates()).isNotEmpty();
        assertThat(response.icdCandidates()).allMatch(candidate ->
                !candidate.uncertain() && candidate.differentialDiagnoses() == null);
        assertThat(response.conflicts()).isEmpty();
        assertThat(response.missingFields()).isEmpty();
        assertThat(response.summary().conflictCount()).isNull();
        assertThat(response.summary().warningCount()).isNull();
        assertThat(response.summary().consistencyLevel()).isNull();
        assertThat(response.summary().consistencyScore()).isNull();
        assertThat(response.summary().nodeCount()).isEqualTo(response.nodes().size());
        assertThat(response.summary().edgeCount()).isEqualTo(response.edges().size());
        assertThat(response.summary().icdCandidateCount()).isEqualTo(response.icdCandidates().size());

        String json = objectMapper.writeValueAsString(response);
        assertThat(json).doesNotContain("CONFLICT", "DIFFERENTIAL", "consistencyScore",
                "differentialDiagnoses");
        assertThat(response.icdCandidates()).extracting(IcdCandidate::code).containsExactly("J06.9");
        assertThat(response.nodes()).extracting(Node::id).doesNotContain("diff:J18.9", "icd:J18.9");
        System.out.println("[clinical-graph normal] recordId=" + response.recordId()
                + " recordNo=" + response.recordNo()
                + " source=" + response.source()
                + " candidate=" + response.icdCandidates().get(0).code()
                + " primary=" + response.icdCandidates().get(0).primary()
                + " generatedAt=" + response.generatedAt());
    }

    @Test
    void doctorFullViewStillContainsConflictAndDifferentialDataBeforeSanitization() throws Exception {
        MedicalRecordClinicalGraphResponse full = service.clinicalGraph(doctor(DOCTOR_STAFF_ID), RECORD_ID);

        String fullJson = objectMapper.writeValueAsString(full);
        assertThat(fullJson).contains("CONFLICT_FEVER_CONTRADICTION", "DIFFERENTIAL",
                "consistencyScore", "differentialDiagnoses");
        assertThat(full.conflicts()).extracting(Conflict::code)
                .contains("CONFLICT_FEVER_CONTRADICTION");
        assertThat(full.nodes()).extracting(Node::type).contains("DIFFERENTIAL");
        assertThat(full.nodes()).extracting(Node::id).contains("diff:J18.9", "icd:J18.9");
        assertThat(full.icdCandidates()).anyMatch(candidate ->
                candidate.code().equals("J06.9") && candidate.differentialDiagnoses() != null
                        && !candidate.differentialDiagnoses().isEmpty());
        assertThat(full.icdCandidates()).anyMatch(candidate ->
                candidate.code().equals("J18.9") && candidate.uncertain());
        assertThat(full.summary().consistencyScore()).isNotNull();
        assertThat(full.summary().conflictCount()).isGreaterThanOrEqualTo(1);
        assertThat(full.edges()).anyMatch(edge -> edge.type().equals("CONFLICT") && edge.conflict());
    }

    @Test
    void sanitizeRebuildsWithoutMutatingTheDoctorResponse() {
        MedicalRecordClinicalGraphResponse full = service.clinicalGraph(doctor(DOCTOR_STAFF_ID), RECORD_ID);

        MedicalRecordClinicalGraphResponse sanitized = ClinicalKnowledgeGraphService.sanitizeForPatient(full);

        assertThat(full.conflicts()).isNotEmpty();
        assertThat(full.nodes()).extracting(Node::type).contains("DIFFERENTIAL");
        assertThat(full.icdCandidates()).anyMatch(candidate -> candidate.differentialDiagnoses() != null
                && !candidate.differentialDiagnoses().isEmpty());
        assertThat(sanitized.conflicts()).isEmpty();
        assertThat(sanitized.nodes()).extracting(Node::type).doesNotContain("DIFFERENTIAL");
        assertThat(sanitized.icdCandidates()).allMatch(candidate -> candidate.differentialDiagnoses() == null);
        assertThat(ClinicalKnowledgeGraphService.sanitizeForPatient(null)).isNull();
    }

    @Test
    void patientCannotReadAnotherPatientsRecord() {
        assertError(() -> service.clinicalGraph(patient(999L), RECORD_ID), ErrorCode.FORBIDDEN);
    }

    @Test
    void otherDoctorCannotReadSomeoneElsesRecord() {
        assertError(() -> service.clinicalGraph(doctor(99L), RECORD_ID), ErrorCode.FORBIDDEN);
        assertError(() -> service.clinicalGraph(
                new CurrentUserInfo(11L, "DOCTOR", Set.of("DOCTOR"), null, null, 10L, 20L,
                        "default", 0L, 0L), RECORD_ID), ErrorCode.FORBIDDEN);
    }

    @Test
    void attendingDoctorAdminAndRootCanReadTheFullGraph() {
        for (CurrentUserInfo user : new CurrentUserInfo[] {
                doctor(DOCTOR_STAFF_ID), admin(), root()}) {
            MedicalRecordClinicalGraphResponse response = service.clinicalGraph(user, RECORD_ID);
            assertThat(response.recordId()).isEqualTo(RECORD_ID);
            assertThat(response.source()).isEqualTo("SAVED_RECORD");
            assertThat(response.conflicts()).isNotEmpty();
            assertThat(response.summary().conflictCount()).isGreaterThanOrEqualTo(1);
            assertThat(response.nodes()).extracting(Node::type).contains("DIFFERENTIAL");
        }
    }

    @Test
    void doctorAdminAndRootCanPreviewDraftGraph() {
        for (CurrentUserInfo user : new CurrentUserInfo[] {
                doctor(DOCTOR_STAFF_ID), admin(), root()}) {
            MedicalRecordClinicalGraphResponse response = service.previewClinicalGraph(user, previewRequest());
            assertThat(response.source()).isEqualTo("DRAFT_PREVIEW");
            assertThat(response.recordId()).isNull();
            assertThat(response.recordNo()).isNull();
            assertThat(response.icdCandidates()).extracting(IcdCandidate::code).contains("J06.9");
            assertThat(response.icdCandidates()).anyMatch(IcdCandidate::primary);
            assertThat(response.edges()).anyMatch(edge -> edge.type().equals("SUPPORTS"));
        }
    }

    @Test
    void missingRecordReturnsNotFoundAfterRoleIndependentLookup() {
        when(recordRepository.findById(404L)).thenReturn(Optional.empty());
        assertError(() -> service.clinicalGraph(doctor(DOCTOR_STAFF_ID), 404L), ErrorCode.NOT_FOUND);
        assertError(() -> service.clinicalGraph(admin(), 404L), ErrorCode.NOT_FOUND);
        assertError(() -> service.previewClinicalGraph(null, previewRequest()), ErrorCode.AUTH_REQUIRED);
    }

    private void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, ErrorCode errorCode) {
        assertThatThrownBy(action)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private BusinessException errorOf(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        try {
            action.call();
        } catch (BusinessException error) {
            return error;
        } catch (Throwable error) {
            throw new AssertionError("expected BusinessException", error);
        }
        throw new AssertionError("expected BusinessException but call succeeded");
    }

    private ClinicalGraphPreviewRequest previewRequest() {
        return new ClinicalGraphPreviewRequest("发热、咽痛伴咳嗽2天",
                "2天前出现发热，伴咽痛、咳嗽，无胸痛", "既往体健", "体温 38.2℃",
                "血常规正常", "对症治疗", "急性上呼吸道感染", "多饮水，注意休息");
    }

    private MedicalRecord record() {
        MedicalRecord record = new MedicalRecord();
        ReflectionTestUtils.setField(record, "id", RECORD_ID);
        record.setRecordNo("MR-TEST-42");
        record.setDoctorStaffId(DOCTOR_STAFF_ID);
        record.setPatientId(PATIENT_ID);
        record.setChiefComplaint("咳嗽3天");
        record.setPresentIllness("无发热，咳嗽3天");
        record.setPastHistory("既往体健");
        record.setPhysicalExam("体温 38.6℃");
        record.setAuxiliaryExamSummary("血常规正常");
        record.setTreatmentSummary("对症治疗");
        record.setDiagnosis("急性上呼吸道感染，待排肺炎");
        record.setTreatmentAdvice("多饮水，注意休息；必要时复诊");
        return record;
    }

    private CurrentUserInfo doctor(Long staffId) {
        return new CurrentUserInfo(10L, "DOCTOR", Set.of("DOCTOR"), null, staffId, 10L, 20L,
                "default", 0L, 0L);
    }

    private CurrentUserInfo patient(Long patientId) {
        return new CurrentUserInfo(20L, "PATIENT", Set.of("PATIENT"), patientId, null, null, null,
                "default", 0L, 0L);
    }

    private CurrentUserInfo admin() {
        return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null, null, null, null,
                "default", 0L, 0L);
    }

    private CurrentUserInfo root() {
        return new CurrentUserInfo(2L, "ROOT", Set.of("ROOT"), null, null, null, null,
                "default", 0L, 0L);
    }
}

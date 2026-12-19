package com.neusoft.cloudclinic.medicalrecord.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUserArgumentResolver;
import com.neusoft.cloudclinic.common.security.CurrentUserHolder;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.medicalrecord.application.MedicalRecordApplicationService;
import com.neusoft.cloudclinic.medicalrecord.domain.ArchiveIssueSeverity;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveStatus;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveIssueResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveReadinessPreviewResponse;
import com.neusoft.cloudclinic.medicalrecord.security.ServiceTokenGuard;
import io.jsonwebtoken.Claims;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalMedicalRecordControllerAiContractTest {

    private final MedicalRecordApplicationService medicalRecordApplicationService =
            mock(MedicalRecordApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("medical-record-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalMedicalRecordController controller = new InternalMedicalRecordController(
                medicalRecordApplicationService, new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void publicArchiveStatusForwardsCurrentDoctorAndReturnsPreviewDirectly() throws Exception {
        var jwt = mock(JwtTokenProvider.class);
        var claims = mock(Claims.class);
        when(jwt.parseClaims("doctor-token")).thenReturn(claims);
        when(jwt.getActiveRole(claims)).thenReturn("DOCTOR");
        when(jwt.getStaffId(claims)).thenReturn(77L);
        var mvc = MockMvcBuilders.standaloneSetup(new MedicalRecordController(medicalRecordApplicationService))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver(jwt)).build();
        when(medicalRecordApplicationService.archiveStatus(any(CurrentUserInfo.class), eq(7001L)))
                .thenReturn(new ArchiveReadinessPreviewResponse(7001L, true, 6001L, "MR6001", "CONFIRMED",
                        CaseArchiveStatus.CHECKED, 9101L, "CA9101", List.of(), List.of(), 0L));
        try {
            mvc.perform(get("/api/medical-records/visit-cases/7001/archive-status")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer doctor-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.archiveStatus").value("CHECKED"))
                    .andExpect(jsonPath("$.data.recordVersion").value(0));
            var captor = ArgumentCaptor.forClass(CurrentUserInfo.class);
            verify(medicalRecordApplicationService).archiveStatus(captor.capture(), eq(7001L));
            assertThat(captor.getValue().getStaffId()).isEqualTo(77L);
        } finally {
            CurrentUserHolder.clear();
        }
    }

    @Test
    void previewReturnsRecordAndExternalBlockingSeparately() throws Exception {
        when(medicalRecordApplicationService.previewArchiveReadiness(any(), eq(7001L)))
                .thenReturn(new ArchiveReadinessPreviewResponse(7001L, true, 6001L, "MR6001", "CONFIRMED",
                        null, null, null,
                        List.of(new ArchiveIssueResponse(ArchiveIssueSeverity.BLOCKING, "UNPAID", "未支付费用")),
                        List.of(), 0L));

        mockMvc.perform(get("/api/internal/medical-record/visit-cases/7001/archive-readiness-preview")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-1"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-1")
                        .header("X-Actor-Role", "DOCTOR")
                        .header("X-Actor-Staff-Id", "77"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordConfirmed").value(true))
                .andExpect(jsonPath("$.data.recordId").value(6001))
                .andExpect(jsonPath("$.data.recordVersion").value(0))
                .andExpect(jsonPath("$.data.externalBlocking[0].code").value("UNPAID"));

        ArgumentCaptor<InternalActorEnvelope> captor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(medicalRecordApplicationService).previewArchiveReadiness(captor.capture(), eq(7001L));
        assertThat(captor.getValue()).isEqualTo(
                new InternalActorEnvelope(null, "DOCTOR", 77L, null, null, null, null));
    }

    @Test
    void previewWithoutActorReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/medical-record/visit-cases/7001/archive-readiness-preview")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-2"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(medicalRecordApplicationService);
    }

    @Test
    void previewWithLegacyArchiveReadinessScopeReturnsScopeDenied() throws Exception {
        mockMvc.perform(get("/api/internal/medical-record/visit-cases/7001/archive-readiness-preview")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("medical-record.archive-readiness.write", "trace-mr-3"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-3")
                        .header("X-Actor-Role", "DOCTOR")
                        .header("X-Actor-Staff-Id", "77"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(medicalRecordApplicationService);
    }

    @Test
    void saveAndArchiveReturnsArchivedStatus() throws Exception {
        when(medicalRecordApplicationService.saveAndArchiveForAi(any(), any(), eq("agent:pa-1:emr")))
                .thenReturn(new AiSaveAndArchiveResponse("ARCHIVED", 7001L, 6001L, "MR6001", 9101L, "CA9101",
                        List.of(), List.of(), true, 1L));

        mockMvc.perform(post("/api/internal/medical-record/ai-save-and-archive")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-4"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-4")
                        .header("Idempotency-Key", "agent:pa-1:emr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveAndArchiveBody(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.recordId").value(6001))
                .andExpect(jsonPath("$.data.archiveId").value(9101))
                .andExpect(jsonPath("$.data.recordVersion").value(1))
                .andExpect(jsonPath("$.data.savedNow").value(true));

        verify(medicalRecordApplicationService).saveAndArchiveForAi(any(), any(), eq("agent:pa-1:emr"));
    }

    @Test
    void continuationAcceptsVersionZeroAndRejectsContent() throws Exception {
        String body = """
                {"actor":{"role":"DOCTOR","staffId":77},"visitCaseId":7001,"operation":"ARCHIVE_EXISTING",
                 "expectedRecordId":6001,"expectedVersion":0,"content":%s}
                """;
        var request = post("/api/internal/medical-record/ai-save-and-archive")
                .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "resume"))
                .header(SecurityConstants.X_TRACE_ID, "resume")
                .header("Idempotency-Key", "resume").contentType(MediaType.APPLICATION_JSON);
        mockMvc.perform(request.content(body.formatted("{}"))).andExpect(status().isBadRequest());
        verifyNoInteractions(medicalRecordApplicationService);
        mockMvc.perform(request.content(body.formatted("null"))).andExpect(status().isOk());
        var captor = ArgumentCaptor.forClass(AiSaveAndArchiveRequest.class);
        verify(medicalRecordApplicationService).saveAndArchiveForAi(any(), captor.capture(), eq("resume"));
        assertThat(captor.getValue().expectedVersion()).isZero();
        assertThat(captor.getValue().expectedRecordId()).isEqualTo(6001L);
    }

    @Test
    void saveAndArchiveCrossDoctorReturns403WithBusinessMessage() throws Exception {
        when(medicalRecordApplicationService.saveAndArchiveForAi(any(), any(), eq("agent:pa-9:emr")))
                .thenThrow(new com.neusoft.cloudclinic.common.exception.BusinessException(
                        com.neusoft.cloudclinic.common.api.ErrorCode.FORBIDDEN, "医生只能操作本人接诊的病历"));

        mockMvc.perform(post("/api/internal/medical-record/ai-save-and-archive")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-9"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-9")
                        .header("Idempotency-Key", "agent:pa-9:emr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveAndArchiveBody(true)))
                .andDo(result -> System.out.println("IDOR anomaly: httpStatus="
                        + result.getResponse().getStatus() + ", body="
                        + result.getResponse().getContentAsString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("医生只能操作本人接诊的病历"));
    }

    @Test
    void saveAndArchiveRequiresIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/internal/medical-record/ai-save-and-archive")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-5"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveAndArchiveBody(true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));

        verifyNoInteractions(medicalRecordApplicationService);
    }

    @Test
    void saveAndArchiveWithoutActorReturns403() throws Exception {
        mockMvc.perform(post("/api/internal/medical-record/ai-save-and-archive")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-6"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-6")
                        .header("Idempotency-Key", "agent:pa-2:emr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveAndArchiveBody(false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(medicalRecordApplicationService);
    }

    @Test
    void saveAndArchiveWithoutContentReturns400() throws Exception {
        mockMvc.perform(post("/api/internal/medical-record/ai-save-and-archive")
                        .header(HttpHeaders.AUTHORIZATION, bearer("medical-record.ai.archive", "trace-mr-7"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-mr-7")
                        .header("Idempotency-Key", "agent:pa-3:emr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor": {"role": "DOCTOR", "staffId": 77}, "visitCaseId": 7001}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(medicalRecordApplicationService);
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "medical-record-service", scope, traceId, null);
    }

    private String saveAndArchiveBody(boolean includeActor) {
        String actor = includeActor
                ? """
                  "actor": {"accountId": 20, "role": "DOCTOR", "staffId": 77,
                            "targetPatientId": 100, "tenantId": "default"},
                  """
                : "";
        return """
                {
                  %s
                  "visitCaseId": 7001,
                  "content": {
                    "chiefComplaint": "咳嗽三天",
                    "presentIllness": "干咳，无发热",
                    "pastHistory": "无特殊病史",
                    "physicalExam": "咽部充血",
                    "auxiliaryExamSummary": "血常规正常",
                    "treatmentSummary": "对症治疗",
                    "diagnosis": "急性上呼吸道感染 (J06.9)",
                    "treatmentAdvice": "多饮水，必要时复诊"
                  }
                }
                """.formatted(actor);
    }
}

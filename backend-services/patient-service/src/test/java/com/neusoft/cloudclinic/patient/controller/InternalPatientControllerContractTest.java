package com.neusoft.cloudclinic.patient.controller;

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
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.patient.application.PatientApplicationService;
import com.neusoft.cloudclinic.patient.application.PreConsultationApplicationService;
import com.neusoft.cloudclinic.patient.domain.PreConsultationStatus;
import com.neusoft.cloudclinic.patient.domain.TriageUrgency;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnResponse;
import com.neusoft.cloudclinic.patient.dto.InternalDoctorInitialSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.InternalPatientSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.PreConsultationMessageResponse;
import com.neusoft.cloudclinic.patient.dto.ValidatePreConsultationBindableResponse;
import com.neusoft.cloudclinic.patient.domain.MessageRole;
import com.neusoft.cloudclinic.patient.security.ServiceTokenGuard;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalPatientControllerContractTest {

    private final PatientApplicationService patientApplicationService = mock(PatientApplicationService.class);
    private final PreConsultationApplicationService preConsultationApplicationService =
            mock(PreConsultationApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("patient-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalPatientController controller = new InternalPatientController(patientApplicationService,
                preConsultationApplicationService, new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void patientSummaryWithoutActorHeadersStaysBackwardCompatible() throws Exception {
        when(patientApplicationService.getInternalSummary(100L, null)).thenReturn(
                new InternalPatientSummaryResponse(100L, "P202612180001", "张三", "13800000001",
                        "青霉素过敏", "高血压 5 年"));

        mockMvc.perform(get("/api/internal/patient/100/summary")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.realName").value("张三"))
                .andExpect(jsonPath("$.data.allergyHistory").value("青霉素过敏"))
                .andExpect(jsonPath("$.data.pastMedicalHistory").value("高血压 5 年"));

        verify(patientApplicationService).getInternalSummary(100L, null);
    }

    @Test
    void patientSummaryCrossPatientActorReturns403() throws Exception {
        InternalActorEnvelope expectedActor = new InternalActorEnvelope(10L, "PATIENT", null, 200L, 200L, null,
                "default");
        when(patientApplicationService.getInternalSummary(eq(100L), eq(expectedActor)))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "患者只能读取本人摘要"));

        mockMvc.perform(get("/api/internal/patient/100/summary")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-2"))
                        .header(InternalActorHeaders.X_ACTOR_ACCOUNT_ID, "10")
                        .header(InternalActorHeaders.X_ACTOR_ROLE, "PATIENT")
                        .header(InternalActorHeaders.X_ACTOR_PATIENT_ID, "200")
                        .header(InternalActorHeaders.X_ACTOR_TARGET_PATIENT_ID, "200")
                        .header(InternalActorHeaders.X_ACTOR_TENANT_ID, "default"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("患者只能读取本人摘要"));
    }

    @Test
    void patientSummaryWithoutReadScopeReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/patient/100/summary")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("patient.preconsultation.write", "trace-p-3")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(patientApplicationService);
    }

    @Test
    void visitCaseSummaryWithoutActorHeadersStaysBackwardCompatible() throws Exception {
        when(preConsultationApplicationService.getDoctorInitialSummaryByVisitCase(801L, null))
                .thenReturn(new InternalDoctorInitialSummaryResponse(501L, 100L, "张三", "咳嗽", "干咳三天",
                        "无特殊病史", "摘要", "分诊摘要", "知识命中", TriageUrgency.MEDIUM,
                        LocalDateTime.of(2026, 12, 18, 10, 0)));

        mockMvc.perform(get("/api/internal/patient/pre-consultations/visit-cases/801/summary")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-4")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(501))
                .andExpect(jsonPath("$.data.patientName").value("张三"));

        verify(preConsultationApplicationService).getDoctorInitialSummaryByVisitCase(801L, null);
    }

    @Test
    void validateBindableReturnsNonBindableResultForBoundSession() throws Exception {
        when(preConsultationApplicationService.validateBindable(501L, 100L))
                .thenReturn(ValidatePreConsultationBindableResponse.notBindable(501L, 100L, "ALREADY_BOUND",
                        900L, PreConsultationStatus.BOUND_REGISTRATION));

        mockMvc.perform(get("/api/internal/patient/pre-consultations/501/validate-bindable")
                        .param("patientId", "100")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bindable").value(false))
                .andExpect(jsonPath("$.data.reason").value("ALREADY_BOUND"))
                .andExpect(jsonPath("$.data.registrationId").value(900));

        verify(preConsultationApplicationService).validateBindable(501L, 100L);
    }

    @Test
    void validateBindableWithoutPatientIdReturns400() throws Exception {
        mockMvc.perform(get("/api/internal/patient/pre-consultations/501/validate-bindable")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-6")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(preConsultationApplicationService);
    }

    @Test
    void aiTurnRequiresIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/internal/patient/pre-consultations/ai-turn")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.preconsultation.write", "trace-p-7"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiTurnBody(true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));

        verifyNoInteractions(preConsultationApplicationService);
    }

    @Test
    void aiTurnPassesBodyActorAndIdempotencyKey() throws Exception {
        AiAgentTurnResponse response = new AiAgentTurnResponse(501L, "PCS202612180001", 100L,
                PreConsultationStatus.TRIAGE_READY, "分诊摘要",
                List.of(new PreConsultationMessageResponse(1L, MessageRole.PATIENT, "咳嗽三天", 1,
                        "patient-preconsultation-v1", null, null)));
        when(preConsultationApplicationService.recordAiAgentTurn(any(), any(), eq("ai-turn-key-1")))
                .thenReturn(response);

        mockMvc.perform(post("/api/internal/patient/pre-consultations/ai-turn")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("patient.preconsultation.write", "trace-p-8"))
                        .header("Idempotency-Key", "ai-turn-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiTurnBody(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.sessionId").value(501))
                .andExpect(jsonPath("$.data.conversationSummary").value("分诊摘要"))
                .andExpect(jsonPath("$.data.messages[0].content").value("咳嗽三天"));

        verify(preConsultationApplicationService).recordAiAgentTurn(
                eq(new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null, "default")),
                any(), eq("ai-turn-key-1"));
    }

    @Test
    void aiTurnWithoutActorReturns403() throws Exception {
        mockMvc.perform(post("/api/internal/patient/pre-consultations/ai-turn")
                        .header(HttpHeaders.AUTHORIZATION,
                                bearer("patient.preconsultation.write", "trace-p-9"))
                        .header("Idempotency-Key", "ai-turn-key-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiTurnBody(false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(preConsultationApplicationService);
    }

    @Test
    void aiTurnWithoutWriteScopeReturns403() throws Exception {
        mockMvc.perform(post("/api/internal/patient/pre-consultations/ai-turn")
                        .header(HttpHeaders.AUTHORIZATION, bearer("patient.summary.read", "trace-p-10"))
                        .header("Idempotency-Key", "ai-turn-key-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiTurnBody(true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(preConsultationApplicationService);
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "patient-service", scope, traceId, null);
    }

    private String aiTurnBody(boolean includeActor) {
        String actor = includeActor
                ? """
                  "actor": {
                    "accountId": 10,
                    "role": "PATIENT",
                    "staffId": null,
                    "patientId": 100,
                    "targetPatientId": 100,
                    "targetDoctorStaffId": null,
                    "tenantId": "default"
                  },
                  """
                : "";
        return """
                {
                  %s
                  "sessionId": null,
                  "chiefComplaint": "咳嗽",
                  "symptomDescription": "干咳三天",
                  "medicalHistory": "无特殊病史",
                  "visitPurpose": "门诊就诊",
                  "userMessage": "咳嗽三天",
                  "assistantMessage": "建议呼吸内科就诊",
                  "conversationSummary": "分诊摘要",
                  "promptVersion": "patient-preconsultation-v1"
                }
                """.formatted(actor);
    }
}

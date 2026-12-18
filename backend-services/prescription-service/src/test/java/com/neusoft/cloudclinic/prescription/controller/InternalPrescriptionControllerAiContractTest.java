package com.neusoft.cloudclinic.prescription.controller;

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
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.prescription.application.PrescriptionApplicationService;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.AiPrescriptionDraftResult;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionAiReviewResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.security.ServiceTokenGuard;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalPrescriptionControllerAiContractTest {

    private final PrescriptionApplicationService prescriptionApplicationService =
            mock(PrescriptionApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("prescription-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalPrescriptionController controller = new InternalPrescriptionController(
                prescriptionApplicationService, new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void byVisitEndpointRequiresActorHeaderAndReadScope() throws Exception {
        when(prescriptionApplicationService.listByVisitForAi(any(), eq(5001L)))
                .thenReturn(List.of(prescriptionResponse()));

        mockMvc.perform(get("/api/internal/prescription/by-visit/5001")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.read", "trace-rx-1"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-1")
                        .header("X-Actor-Role", "DOCTOR")
                        .header("X-Actor-Staff-Id", "77")
                        .header("X-Actor-Target-Patient-Id", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].id").value(1500))
                .andExpect(jsonPath("$.data[0].status").value("DRAFT"));

        ArgumentCaptor<InternalActorEnvelope> captor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(prescriptionApplicationService).listByVisitForAi(captor.capture(), eq(5001L));
        assertThat(captor.getValue()).isEqualTo(
                new InternalActorEnvelope(null, "DOCTOR", 77L, null, 100L, null, null));
    }

    @Test
    void byVisitEndpointWithoutActorReturns403() throws Exception {
        mockMvc.perform(get("/api/internal/prescription/by-visit/5001")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.read", "trace-rx-2"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    @Test
    void byVisitEndpointWithAiSaveScopeOnlyReturnsScopeDenied() throws Exception {
        mockMvc.perform(get("/api/internal/prescription/by-visit/5001")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-3"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-3")
                        .header("X-Actor-Role", "DOCTOR")
                        .header("X-Actor-Staff-Id", "77"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    @Test
    void saveDraftReturnsDraftStatusAndPropagatesIdempotencyKey() throws Exception {
        when(prescriptionApplicationService.saveAiDraft(any(), any(), eq("agent:pa-1:rx:draft")))
                .thenReturn(new AiPrescriptionDraftResult(1500L, "RX1500", 0L, PrescriptionStatus.DRAFT));

        mockMvc.perform(post("/api/internal/prescription/ai-save-draft")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-4"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-4")
                        .header("Idempotency-Key", "agent:pa-1:rx:draft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prescriptionId").value(1500))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        ArgumentCaptor<InternalActorEnvelope> captor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(prescriptionApplicationService).saveAiDraft(captor.capture(), any(),
                eq("agent:pa-1:rx:draft"));
        assertThat(captor.getValue()).isEqualTo(
                new InternalActorEnvelope(20L, "DOCTOR", 77L, null, 100L, null, "default"));
    }

    @Test
    void saveDraftWithoutIdempotencyKeyReturns400() throws Exception {
        mockMvc.perform(post("/api/internal/prescription/ai-save-draft")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-5"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    @Test
    void saveDraftWithEmptyItemsReturns400() throws Exception {
        mockMvc.perform(post("/api/internal/prescription/ai-save-draft")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-6"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-6")
                        .header("Idempotency-Key", "agent:pa-2:rx:draft")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor": {"role": "DOCTOR", "staffId": 77}, "visitCaseId": 5001, "items": []}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    @Test
    void saveReviewReturnsReadyForConfirmRecord() throws Exception {
        when(prescriptionApplicationService.saveAiReview(any(), any(), eq("agent:pa-1:rx:review")))
                .thenReturn(new PrescriptionAiReviewResponse(3300L, 1500L, 0L,
                        PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "HIGH", "建议按说明书使用",
                        "未发现明确药物相互作用风险", "{\"aiRecordId\":\"AIR-7001\"}", null, null, 0L));

        mockMvc.perform(post("/api/internal/prescription/ai-save-review")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-7"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-7")
                        .header("Idempotency-Key", "agent:pa-1:rx:review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reviewBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewStatus").value("READY_FOR_CONFIRM"))
                .andExpect(jsonPath("$.data.riskLevel").value("HIGH"));

        verify(prescriptionApplicationService).saveAiReview(any(), any(), eq("agent:pa-1:rx:review"));
    }

    @Test
    void saveReviewWithoutAiRecordIdReturns400() throws Exception {
        mockMvc.perform(post("/api/internal/prescription/ai-save-review")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-8"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-8")
                        .header("Idempotency-Key", "agent:pa-3:rx:review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"prescriptionId": 1500, "prescriptionVersion": 0, "aiRecordId": " ",
                                 "rawResult": "{}"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    @Test
    void confirmUsesAiSaveScopeAndPropagatesIdempotencyKey() throws Exception {
        when(prescriptionApplicationService.confirmAi(any(), any(), eq("agent:pa-1:rx:confirm")))
                .thenReturn(prescriptionResponse());

        mockMvc.perform(post("/api/internal/prescription/ai-confirm")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-9"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-9")
                        .header("Idempotency-Key", "agent:pa-1:rx:confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor": {"accountId": 20, "role": "DOCTOR", "staffId": 77,
                                           "targetDoctorStaffId": 77, "tenantId": "default"},
                                 "prescriptionId": 1500, "aiReviewRecordId": 3300,
                                 "manualOverrideReason": "已与患者沟通风险并获知情同意"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1500));

        verify(prescriptionApplicationService).confirmAi(any(), any(), eq("agent:pa-1:rx:confirm"));
    }

    @Test
    void confirmHighRiskWithoutManualOverrideReturns409() throws Exception {
        when(prescriptionApplicationService.confirmAi(any(), any(), eq("agent:pa-9:rx:confirm")))
                .thenThrow(new com.neusoft.cloudclinic.common.exception.BusinessException(
                        com.neusoft.cloudclinic.common.api.ErrorCode.STATE_CONFLICT,
                        "AI_HIGH_RISK_OVERRIDE_REQUIRED: a manualOverrideReason of at least 4 characters is required"));

        mockMvc.perform(post("/api/internal/prescription/ai-confirm")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.ai.save", "trace-rx-11"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-11")
                        .header("Idempotency-Key", "agent:pa-9:rx:confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actor": {"role": "DOCTOR", "staffId": 77},
                                 "prescriptionId": 1500, "aiReviewRecordId": 3300}
                                """))
                .andDo(result -> System.out.println("high-risk anomaly: httpStatus="
                        + result.getResponse().getStatus() + ", body="
                        + result.getResponse().getContentAsString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"))
                .andExpect(jsonPath("$.message").value(
                        "AI_HIGH_RISK_OVERRIDE_REQUIRED: a manualOverrideReason of at least 4 characters is required"));
    }

    @Test
    void confirmWithReadScopeOnlyReturnsScopeDenied() throws Exception {
        mockMvc.perform(post("/api/internal/prescription/ai-confirm")
                        .header(HttpHeaders.AUTHORIZATION, bearer("prescription.read", "trace-rx-10"))
                        .header(SecurityConstants.X_TRACE_ID, "trace-rx-10")
                        .header("Idempotency-Key", "agent:pa-2:rx:confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"prescriptionId": 1500, "aiReviewRecordId": 3300}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(prescriptionApplicationService);
    }

    private PrescriptionResponse prescriptionResponse() {
        return new PrescriptionResponse(1500L, "RX1500", PrescriptionStatus.DRAFT, null, 5001L, 900L, 100L,
                77L, 2L, "上呼吸道感染", null, new BigDecimal("25.00"), null, null, null, null, null, null, null,
                null, null, null, null, null, null, 0L, List.of(), null, null);
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "prescription-service", scope, traceId, null);
    }

    private String draftBody() {
        return """
                {
                  "actor": {"accountId": 20, "role": "DOCTOR", "staffId": 77,
                            "targetPatientId": 100, "tenantId": "default"},
                  "visitCaseId": 5001,
                  "diagnosisSummary": "上呼吸道感染",
                  "items": [
                    {"drugId": 1, "drugName": "阿莫西林胶囊", "dosage": "0.5g", "usageMethod": "口服",
                     "frequency": "每日三次", "durationDays": 3, "quantity": 2, "unitPrice": 0.01}
                  ]
                }
                """;
    }

    private String reviewBody() {
        return """
                {
                  "actor": {"accountId": 20, "role": "DOCTOR", "staffId": 77, "tenantId": "default"},
                  "prescriptionId": 1500,
                  "prescriptionVersion": 0,
                  "aiRecordId": "AIR-7001",
                  "riskLevel": "HIGH",
                  "deterministicDdiRisk": "LOW",
                  "degraded": false,
                  "medicationSuggestions": "建议按说明书使用",
                  "interactionWarnings": "未发现明确药物相互作用风险",
                  "rawResult": "{\\"summary\\":\\"ok\\"}"
                }
                """;
    }
}
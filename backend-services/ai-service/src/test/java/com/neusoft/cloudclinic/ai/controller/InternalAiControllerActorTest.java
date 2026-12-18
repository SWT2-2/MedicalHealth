package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.security.ServiceTokenGuard;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies the internal entry point parses the optional {@code X-Actor-*} envelope and the
 * {@code X-Trace-Id} and passes both into {@code AiApplicationService.invokeInternal(...)}.
 */
class InternalAiControllerActorTest {

    @Test
    void invokeParsesActorHeadersAndPropagatesTraceIdIntoInvokeInternal() throws Exception {
        AiApplicationService aiApplicationService = mock(AiApplicationService.class);
        ServiceTokenGuard guard = mock(ServiceTokenGuard.class);
        when(guard.requireScope(eq("Bearer service-token"), eq("ai.scene.invoke"),
                eq("trace-internal-ai-1"))).thenReturn(null);
        AiSceneResponse response = new AiSceneResponse(9001L, "AIR2026121800001",
                AiScenario.PRESCRIPTION_REVIEW, AiCallStatus.SUCCEEDED, AiCallMode.SPRING_AI,
                "prescription-review-v1", false, Map.of("riskLevel", "CRITICAL"), List.of(), Map.of());
        when(aiApplicationService.invokeInternal(any(), eq("idem-internal-ai-1"), any(),
                eq("trace-internal-ai-1"))).thenReturn(response);
        InternalAiController controller = new InternalAiController(aiApplicationService, guard);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(
                        new ObjectMapper().registerModule(new JavaTimeModule())))
                .build();

        mockMvc.perform(post("/api/internal/ai/scenes/invoke")
                        .header("Authorization", "Bearer service-token")
                        .header("X-Trace-Id", "trace-internal-ai-1")
                        .header("Idempotency-Key", "idem-internal-ai-1")
                        .header("X-Actor-Account-Id", "20")
                        .header("X-Actor-Role", "DOCTOR")
                        .header("X-Actor-Staff-Id", "77")
                        .header("X-Actor-Target-Patient-Id", "100")
                        .header("X-Actor-Target-Doctor-Staff-Id", "77")
                        .header("X-Actor-Tenant-Id", "default")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scenario":"PRESCRIPTION_REVIEW","businessType":"PRESCRIPTION",
                                 "businessId":"1500","patientId":100,"operatorStaffId":77,
                                 "input":{"prescription":{"prescriptionId":1500}}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.aiRecordId").value(9001))
                .andExpect(jsonPath("$.data.result.riskLevel").value("CRITICAL"));

        ArgumentCaptor<InternalActorEnvelope> actorCaptor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(aiApplicationService).invokeInternal(any(), eq("idem-internal-ai-1"), actorCaptor.capture(),
                eq("trace-internal-ai-1"));
        assertThat(actorCaptor.getValue()).isEqualTo(
                new InternalActorEnvelope(20L, "DOCTOR", 77L, null, 100L, 77L, "default"));
        System.out.println("internal-ai actor propagation: httpStatus=200, aiRecordId=9001, actor="
                + actorCaptor.getValue() + ", traceId=trace-internal-ai-1");
    }

    @Test
    void invokeWithoutActorHeadersPassesNullEnvelopeToBeDegradedGracefully() throws Exception {
        AiApplicationService aiApplicationService = mock(AiApplicationService.class);
        ServiceTokenGuard guard = mock(ServiceTokenGuard.class);
        when(guard.requireScope(any(), any(), any())).thenReturn(null);
        when(aiApplicationService.invokeInternal(any(), any(), any(), any()))
                .thenReturn(new AiSceneResponse(9002L, "AIR2026121800002", AiScenario.PRESCRIPTION_REVIEW,
                        AiCallStatus.SUCCEEDED, AiCallMode.SPRING_AI, "prescription-review-v1", false,
                        Map.of("riskLevel", "LOW"), List.of(), Map.of()));
        InternalAiController controller = new InternalAiController(aiApplicationService, guard);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(
                        new ObjectMapper().registerModule(new JavaTimeModule())))
                .build();

        mockMvc.perform(post("/api/internal/ai/scenes/invoke")
                        .header("Authorization", "Bearer service-token")
                        .header("Idempotency-Key", "idem-internal-ai-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scenario":"PRESCRIPTION_REVIEW","businessType":"PRESCRIPTION",
                                 "businessId":"1501","patientId":100,"operatorStaffId":77,"input":{}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aiRecordId").value(9002));

        ArgumentCaptor<InternalActorEnvelope> actorCaptor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(aiApplicationService).invokeInternal(any(), eq("idem-internal-ai-2"), actorCaptor.capture(), any());
        assertThat(actorCaptor.getValue()).isNull();
    }
}

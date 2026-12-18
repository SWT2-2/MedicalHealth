package com.neusoft.cloudclinic.registration.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
import com.neusoft.cloudclinic.registration.application.RegistrationApplicationService;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.AiRegistrationResult;
import com.neusoft.cloudclinic.registration.security.ServiceTokenGuard;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalRegistrationControllerAiCreateContractTest {

    private final RegistrationApplicationService registrationApplicationService =
            mock(RegistrationApplicationService.class);
    private ServiceTokenProvider tokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("registration-contract-test-secret-0123456789abcdef");
        tokenProvider = new ServiceTokenProvider(properties);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        InternalRegistrationController controller = new InternalRegistrationController(registrationApplicationService,
                new ServiceTokenGuard(tokenProvider));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void aiCreateReturnsMappedRegistrationResult() throws Exception {
        when(registrationApplicationService.createForAi(any(), any(),
                eq("ai-reg-key-1"), eq("trace-reg-1")))
                .thenReturn(new AiRegistrationResult(900L, "REG900", RegistrationStatus.WAITING_PAYMENT,
                        new BigDecimal("15.00"), 7001L));

        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.ai.create", "trace-reg-1"))
                        .header("Idempotency-Key", "ai-reg-key-1")
                        .header(SecurityConstants.X_TRACE_ID, "trace-reg-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiCreateBody(true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.registrationId").value(900))
                .andExpect(jsonPath("$.data.registrationNo").value("REG900"))
                .andExpect(jsonPath("$.data.status").value("WAITING_PAYMENT"))
                .andExpect(jsonPath("$.data.chargeBillId").value(7001));

        ArgumentCaptor<InternalActorEnvelope> actorCaptor = ArgumentCaptor.forClass(InternalActorEnvelope.class);
        verify(registrationApplicationService).createForAi(actorCaptor.capture(), any(),
                eq("ai-reg-key-1"), eq("trace-reg-1"));
        assertThat(actorCaptor.getValue())
                .isEqualTo(new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null, "default"));
    }

    @Test
    void aiCreateWithAlreadyBoundSessionReturns409WithReason() throws Exception {
        when(registrationApplicationService.createForAi(any(), any(), eq("ai-reg-key-9"), eq("trace-reg-9")))
                .thenThrow(new com.neusoft.cloudclinic.common.exception.BusinessException(
                        com.neusoft.cloudclinic.common.api.ErrorCode.STATE_CONFLICT,
                        "预问诊会话不可绑定：ALREADY_BOUND"));

        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.ai.create", "trace-reg-9"))
                        .header("Idempotency-Key", "ai-reg-key-9")
                        .header(SecurityConstants.X_TRACE_ID, "trace-reg-9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiCreateBody(true)))
                .andDo(result -> System.out.println("dirty-input anomaly: httpStatus="
                        + result.getResponse().getStatus() + ", body="
                        + result.getResponse().getContentAsString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"))
                .andExpect(jsonPath("$.message").value("预问诊会话不可绑定：ALREADY_BOUND"));
    }

    @Test
    void aiCreateRequiresIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.ai.create", "trace-reg-2"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiCreateBody(true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));

        verifyNoInteractions(registrationApplicationService);
    }

    @Test
    void aiCreateWithoutActorReturns403() throws Exception {
        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.ai.create", "trace-reg-3"))
                        .header("Idempotency-Key", "ai-reg-key-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiCreateBody(false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(registrationApplicationService);
    }

    @Test
    void aiCreateWithoutAiScopeReturns403() throws Exception {
        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.payment.apply", "trace-reg-4"))
                        .header("Idempotency-Key", "ai-reg-key-4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(aiCreateBody(true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));

        verifyNoInteractions(registrationApplicationService);
    }

    @Test
    void aiCreateWithoutScheduleIdReturns400() throws Exception {
        mockMvc.perform(post("/api/internal/registration/ai-create")
                        .header(HttpHeaders.AUTHORIZATION, bearer("registration.ai.create", "trace-reg-5"))
                        .header("Idempotency-Key", "ai-reg-key-5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scheduleId": null, "preConsultationSessionId": 501}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(registrationApplicationService);
    }

    private String bearer(String scope, String traceId) {
        return "Bearer " + tokenProvider.generateToken("ai-service", "registration-service", scope, traceId, null);
    }

    private String aiCreateBody(boolean includeActor) {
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
                  "scheduleId": 3001,
                  "preConsultationSessionId": 501
                }
                """.formatted(actor);
    }
}
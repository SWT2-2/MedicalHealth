package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.ai.agent.AiAgentResponse;
import com.neusoft.cloudclinic.ai.agent.MedicalRecordAgentService;
import com.neusoft.cloudclinic.ai.agent.PrescriptionAgentService;
import com.neusoft.cloudclinic.ai.agent.TriageAgentService;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.dto.TriageConfirmRequest;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * HTTP contract tests for {@code /api/ai/agent/triage/*}: principal binding, JSON validation,
 * mandatory {@code Idempotency-Key} on confirm and the 403 propagation for tampered / cross-user
 * confirmation tokens.
 */
@WebMvcTest(AiAgentController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        AiAgentController.class,
        GlobalExceptionHandler.class,
        AiAgentTriageControllerTest.CurrentUserResolverConfig.class
})
class AiAgentTriageControllerTest {

    private static final String PATIENT_TOKEN = "Bearer patient-token";
    private static final String DOCTOR_TOKEN = "Bearer doctor-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TriageAgentService triageAgentService;

    @MockitoBean
    private PrescriptionAgentService prescriptionAgentService;

    @MockitoBean
    private MedicalRecordAgentService medicalRecordAgentService;

    @Test
    void chatEndpointBindsPatientPrincipalAndReturnsAgentResponse() throws Exception {
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("recommendedDepartments",
                List.of(Map.<String, Object>of("departmentId", 2L, "departmentName", "呼吸内科")));
        structuredData.put("availableSchedules",
                List.of(Map.<String, Object>of("scheduleId", 3001L, "doctorName", "李医生")));
        AiAgentResponse response = new AiAgentResponse(88L, AiScenario.TRIAGE_AGENT,
                TriageAgentService.STAGE_TRIAGE_CHAT, "建议呼吸内科就诊", structuredData, null,
                List.of(new ToolCallTrace("listDepartments", "{}", "{\"count\":1}", true, 3L)),
                List.of(), AiCallMode.SPRING_AI);
        when(triageAgentService.chat(any(), any(), eq("trace-web-chat-1"))).thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/triage/chat")
                        .header("Authorization", PATIENT_TOKEN)
                        .header("X-Trace-Id", "trace-web-chat-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"咳嗽三天","chiefComplaint":"咳嗽","departmentId":2,
                                 "selectedScheduleId":3001}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(88))
                .andExpect(jsonPath("$.data.scenario").value("TRIAGE_AGENT"))
                .andExpect(jsonPath("$.data.stage").value("TRIAGE_CHAT"))
                .andExpect(jsonPath("$.data.mode").value("SPRING_AI"))
                .andExpect(jsonPath("$.data.structuredData.recommendedDepartments[0].departmentName")
                        .value("呼吸内科"))
                .andExpect(jsonPath("$.data.toolCalls[0].toolName").value("listDepartments"))
                .andExpect(jsonPath("$.data.pendingAction").doesNotExist());

        ArgumentCaptor<CurrentUserInfo> userCaptor = ArgumentCaptor.forClass(CurrentUserInfo.class);
        ArgumentCaptor<TriageChatRequest> requestCaptor = ArgumentCaptor.forClass(TriageChatRequest.class);
        verify(triageAgentService).chat(userCaptor.capture(), requestCaptor.capture(), eq("trace-web-chat-1"));
        assertThat(userCaptor.getValue().getActiveRole()).isEqualTo("PATIENT");
        assertThat(userCaptor.getValue().getPatientId()).isEqualTo(7L);
        assertThat(requestCaptor.getValue().message()).isEqualTo("咳嗽三天");
        assertThat(requestCaptor.getValue().chiefComplaint()).isEqualTo("咳嗽");
        assertThat(requestCaptor.getValue().departmentId()).isEqualTo(2L);
        assertThat(requestCaptor.getValue().selectedScheduleId()).isEqualTo(3001L);
        System.out.println("controller triage-chat normal-path: recordId=88, stage=TRIAGE_CHAT, "
                + "patientId=7, toolCalls=listDepartments");
    }

    @Test
    void chatEndpointRejectsBlankMessageWith400() throws Exception {
        mockMvc.perform(post("/api/ai/agent/triage/chat")
                        .header("Authorization", PATIENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(triageAgentService);
    }

    @Test
    void confirmEndpointRequiresIdempotencyKeyHeaderAndReturns400() throws Exception {
        mockMvc.perform(post("/api/ai/agent/triage/confirm")
                        .header("Authorization", PATIENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-88","confirmationToken":"token-123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));
        verifyNoInteractions(triageAgentService);
        System.out.println("controller triage-confirm missing-idempotency anomaly: httpStatus=400, "
                + "code=VALIDATION_FAILED, message=Idempotency-Key is required");
    }

    @Test
    void confirmEndpointPropagatesTamperedAndCrossUserTokensAs403() throws Exception {
        when(triageAgentService.confirm(any(), any(), eq("idem-web-tamper"), eq("trace-web-confirm-2")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "confirmationToken mismatch"));
        mockMvc.perform(post("/api/ai/agent/triage/confirm")
                        .header("Authorization", PATIENT_TOKEN)
                        .header("Idempotency-Key", "idem-web-tamper")
                        .header("X-Trace-Id", "trace-web-confirm-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-88","confirmationToken":"tampered-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("confirmationToken mismatch"));

        when(triageAgentService.confirm(any(), any(), eq("idem-web-cross"), eq("trace-web-confirm-3")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action belongs to another patient"));
        mockMvc.perform(post("/api/ai/agent/triage/confirm")
                        .header("Authorization", PATIENT_TOKEN)
                        .header("Idempotency-Key", "idem-web-cross")
                        .header("X-Trace-Id", "trace-web-confirm-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-99","confirmationToken":"other-patient-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("pending action belongs to another patient"));
    }

    @Test
    void confirmEndpointPassesIdempotencyKeyAndReturnsRegistrationPayload() throws Exception {
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("pendingActionId", "pa-88");
        structuredData.put("registrationId", 9001L);
        structuredData.put("registrationNo", "REG2026122000000001");
        structuredData.put("status", "WAITING_PAYMENT");
        structuredData.put("registrationFee", new BigDecimal("15.00"));
        structuredData.put("chargeBillId", 7001L);
        AiAgentResponse response = new AiAgentResponse(99L, AiScenario.TRIAGE_AGENT,
                TriageAgentService.STAGE_TRIAGE_CONFIRMED, "挂号已确认，请及时支付挂号费。", structuredData,
                null, List.of(new ToolCallTrace("createRegistration", "{}", "{\"registrationId\":9001}",
                        true, 5L)), List.of(), AiCallMode.SPRING_AI);
        when(triageAgentService.confirm(any(), any(), eq("idem-web-1"), eq("trace-web-confirm-1")))
                .thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/triage/confirm")
                        .header("Authorization", PATIENT_TOKEN)
                        .header("Idempotency-Key", "idem-web-1")
                        .header("X-Trace-Id", "trace-web-confirm-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-88","confirmationToken":"token-123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(99))
                .andExpect(jsonPath("$.data.stage").value("TRIAGE_CONFIRMED"))
                .andExpect(jsonPath("$.data.structuredData.registrationId").value(9001))
                .andExpect(jsonPath("$.data.structuredData.registrationNo").value("REG2026122000000001"))
                .andExpect(jsonPath("$.data.structuredData.status").value("WAITING_PAYMENT"))
                .andExpect(jsonPath("$.data.structuredData.registrationFee").value(15.00))
                .andExpect(jsonPath("$.data.structuredData.chargeBillId").value(7001))
                .andExpect(jsonPath("$.data.toolCalls[0].toolName").value("createRegistration"))
                .andExpect(jsonPath("$.data.mode").value("SPRING_AI"));

        ArgumentCaptor<CurrentUserInfo> userCaptor = ArgumentCaptor.forClass(CurrentUserInfo.class);
        ArgumentCaptor<TriageConfirmRequest> requestCaptor = ArgumentCaptor.forClass(TriageConfirmRequest.class);
        verify(triageAgentService).confirm(userCaptor.capture(), requestCaptor.capture(), eq("idem-web-1"),
                eq("trace-web-confirm-1"));
        assertThat(userCaptor.getValue().getActiveRole()).isEqualTo("PATIENT");
        assertThat(userCaptor.getValue().getPatientId()).isEqualTo(7L);
        assertThat(requestCaptor.getValue().pendingActionId()).isEqualTo("pa-88");
        assertThat(requestCaptor.getValue().confirmationToken()).isEqualTo("token-123");
        System.out.println("controller triage-confirm normal-path: recordId=99, registrationId=9001, "
                + "registrationNo=REG2026122000000001, status=WAITING_PAYMENT, idempotencyKey=idem-web-1");
    }

    static class CurrentUserResolverConfig implements WebMvcConfigurer {

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(CurrentUser.class)
                            && parameter.getParameterType().equals(CurrentUserInfo.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                    if (request == null) {
                        return null;
                    }
                    if (PATIENT_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(2001L, "PATIENT", Set.of("PATIENT"), 7L,
                                null, null, null, "default", 1L, 1L);
                    }
                    if (DOCTOR_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(3001L, "DOCTOR", Set.of("DOCTOR"), null,
                                77L, null, null, "default", 1L, 1L);
                    }
                    return null;
                }
            });
        }
    }
}

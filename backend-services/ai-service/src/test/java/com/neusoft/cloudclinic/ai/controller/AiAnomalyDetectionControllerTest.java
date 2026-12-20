package com.neusoft.cloudclinic.ai.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.ai.application.AiOpsDashboardService;
import com.neusoft.cloudclinic.ai.dto.AiAnomalyDetectionResponse;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class AiAnomalyDetectionControllerTest {

    @Test
    void adminReceivesAnomalyDetectionSnapshotAndPatientIsRejected() throws Exception {
        AiOpsDashboardService service = mock(AiOpsDashboardService.class);
        when(service.getAnomalyDetection()).thenReturn(new AiAnomalyDetectionResponse(
                "2026-01-02T03:04:05Z", "MEDIUM", 1,
                List.of(new AiAnomalyDetectionResponse.Anomaly("AI_DEGRADATION_RATE_MEDIUM", "MEDIUM",
                        "AI 调用降级率达到 30%", "degradedRate", "33.3%", ">= 30.0%"))));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AiOpsDashboardController(service))
                .setCustomArgumentResolvers(new CurrentUserResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        String adminBody = mockMvc.perform(get("/api/ai/ops/anomaly-detection").header("Authorization", "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.generatedAt").value("2026-01-02T03:04:05Z"))
                .andExpect(jsonPath("$.data.overallRiskLevel").value("MEDIUM"))
                .andExpect(jsonPath("$.data.anomalyCount").value(1))
                .andExpect(jsonPath("$.data.anomalies[0].code").value("AI_DEGRADATION_RATE_MEDIUM"))
                .andExpect(jsonPath("$.data.anomalies[0].severity").value("MEDIUM"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        System.out.println("[ai-anomaly normal] status=200 body=" + adminBody);

        var forbiddenResult = mockMvc.perform(get("/api/ai/ops/anomaly-detection")
                        .header("Authorization", "Bearer patient"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andReturn();
        System.out.println("[ai-anomaly forbidden] status="
                + forbiddenResult.getResponse().getStatus()
                + " body=" + forbiddenResult.getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    static class CurrentUserResolver implements HandlerMethodArgumentResolver {

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(CurrentUser.class)
                    && parameter.getParameterType().equals(CurrentUserInfo.class);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            String authorization = webRequest.getHeader("Authorization");
            if ("Bearer admin".equals(authorization)) {
                return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null, null, null, null,
                        "default", 0L, 0L);
            }
            if ("Bearer patient".equals(authorization)) {
                return new CurrentUserInfo(2L, "PATIENT", Set.of("PATIENT"), 100L, null, null, null,
                        "default", 0L, 0L);
            }
            return null;
        }
    }
}

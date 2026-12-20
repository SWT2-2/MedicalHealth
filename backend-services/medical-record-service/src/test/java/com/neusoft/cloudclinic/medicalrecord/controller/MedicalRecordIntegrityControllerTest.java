package com.neusoft.cloudclinic.medicalrecord.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicalrecord.application.MedicalRecordApplicationService;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordIntegrityResponse;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class MedicalRecordIntegrityControllerTest {

    @Test
    void integrityEndpointReturnsDigestContract() throws Exception {
        MedicalRecordApplicationService service = mock(MedicalRecordApplicationService.class);
        when(service.integrity(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(42L)))
                .thenReturn(new MedicalRecordIntegrityResponse(42L, "MD5",
                        "5d41402abc4b2a76b9719d911017c592", true, "2026-01-02T03:04:05Z"));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new MedicalRecordController(service))
                .setCustomArgumentResolvers(new CurrentUserResolver())
                .build();

        String body = mockMvc.perform(get("/api/medical-records/42/integrity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(42))
                .andExpect(jsonPath("$.data.digestAlgorithm").value("MD5"))
                .andExpect(jsonPath("$.data.contentDigest").value("5d41402abc4b2a76b9719d911017c592"))
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.checkedAt").value("2026-01-02T03:04:05Z"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        System.out.println("[medical-record-integrity normal] status=200 body=" + body);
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
            return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 60L, 10L, 20L,
                    "default", 0L, 0L);
        }
    }
}

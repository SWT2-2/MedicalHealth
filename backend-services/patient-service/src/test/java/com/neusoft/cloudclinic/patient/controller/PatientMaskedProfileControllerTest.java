package com.neusoft.cloudclinic.patient.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.application.PatientApplicationService;
import com.neusoft.cloudclinic.patient.domain.IdDocumentType;
import com.neusoft.cloudclinic.patient.dto.PatientMaskedProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileResponse;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class PatientMaskedProfileControllerTest {

    @Test
    void maskedEndpointIsMappedAtPatientsMeMasked() throws Exception {
        PatientApplicationService service = mock(PatientApplicationService.class);
        when(service.getMaskedProfile(any())).thenReturn(new PatientMaskedProfileResponse(100L,
                "P202612180001", "张*", "138****0001", "110101********4567", IdDocumentType.ID_CARD));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new PatientProfileController(service))
                .setCustomArgumentResolvers(new CurrentUserResolver())
                .build();

        String body = mockMvc.perform(get("/api/patients/me/masked"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.patientId").value(100))
                .andExpect(jsonPath("$.data.maskedName").value("张*"))
                .andExpect(jsonPath("$.data.maskedPhone").value("138****0001"))
                .andExpect(jsonPath("$.data.maskedIdDocumentNo").value("110101********4567"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        System.out.println("[patient-masked normal] status=200 body=" + body);
    }

    @Test
    void existingProfilePathStillWorksAfterMethodMappingRefactor() throws Exception {
        PatientApplicationService service = mock(PatientApplicationService.class);
        when(service.getProfile(any())).thenReturn(new PatientProfileResponse(100L, "P202612180001",
                "张三", null, null, "13800000001", null, IdDocumentType.ID_CARD,
                "110101199003074567", null, null, null, null, null, null, 1L));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new PatientProfileController(service))
                .setCustomArgumentResolvers(new CurrentUserResolver())
                .build();

        mockMvc.perform(get("/api/patient/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.phone").value("13800000001"));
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
            return new CurrentUserInfo(10L, "PATIENT", Set.of("PATIENT"), 100L, null, null, null,
                    "default", 0L, 0L);
        }
    }
}

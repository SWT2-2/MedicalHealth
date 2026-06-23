package com.neusoft.cloudclinic.patient.controller;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.application.PatientApplicationService;
import com.neusoft.cloudclinic.patient.application.PatientLoginApplicationService;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.PatientInfoResponse;
import com.neusoft.cloudclinic.patient.dto.PatientLoginRequest;
import com.neusoft.cloudclinic.patient.dto.PatientLoginResponse;
import com.neusoft.cloudclinic.patient.dto.PatientRegisterResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PatientCompatController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        PatientCompatController.class,
        GlobalExceptionHandler.class,
        PatientCompatControllerTest.CurrentUserResolverConfig.class
})
class PatientCompatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PatientApplicationService patientApplicationService;

    @MockBean
    private PatientLoginApplicationService patientLoginApplicationService;

    @Test
    void registerBindsPostBodyAndWrapsResult() throws Exception {
        when(patientApplicationService.register(any())).thenReturn(new PatientRegisterResponse(
                1L, "P202606170001", ProfileStatus.INCOMPLETE, AccountBindingStatus.BOUND, null));

        mockMvc.perform(post("/api/patient/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"张三\",\"phone\":\"13800000001\",\"password\":\"password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.patientId").value(1))
                .andExpect(jsonPath("$.data.accountBindingStatus").value("BOUND"));

        verify(patientApplicationService).register(any());
    }

    @Test
    void registerValidationFailureReturnsValidationError() throws Exception {
        mockMvc.perform(post("/api/patient/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"\",\"phone\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(patientApplicationService);
    }

    @Test
    void loginBindsPostBodyAndWrapsResult() throws Exception {
        when(patientLoginApplicationService.login(any())).thenReturn(new PatientLoginResponse(
                "access", "refresh", "Bearer", 3600, "PATIENT", Set.of("PATIENT"), 0, 0,
                100L, ProfileStatus.INCOMPLETE, List.of()));

        mockMvc.perform(post("/api/patient/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"13800000001\",\"password\":\"pass\",\"captcha\":\"7K4D\",\"tenant\":\"default\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        ArgumentCaptor<PatientLoginRequest> requestCaptor = ArgumentCaptor.forClass(PatientLoginRequest.class);
        verify(patientLoginApplicationService).login(requestCaptor.capture());
        assertThat(requestCaptor.getValue().captcha()).isEqualTo("7K4D");
        assertThat(requestCaptor.getValue().tenant()).isEqualTo("default");
    }

    @Test
    void loginValidationFailureReturnsValidationError() throws Exception {
        mockMvc.perform(post("/api/patient/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void infoBindsCurrentUserAndWrapsResult() throws Exception {
        when(patientApplicationService.getInfo(CurrentUserResolverConfig.TEST_USER)).thenReturn(infoResponse());

        mockMvc.perform(get("/api/patient/info")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));
    }

    @Test
    void infoWithoutCurrentUserReturnsAuthRequired() throws Exception {
        when(patientApplicationService.getInfo(null)).thenThrow(new BusinessException(ErrorCode.AUTH_REQUIRED));

        mockMvc.perform(get("/api/patient/info"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    private PatientInfoResponse infoResponse() {
        return new PatientInfoResponse(100L, "P202606170001", "张三", "13800000001",
                PatientStatus.ACTIVE, ProfileStatus.INCOMPLETE, AccountBindingStatus.UNBOUND, 0L, null, null);
    }

    @TestConfiguration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {
        static final String USER_TOKEN = "Bearer user-token";
        static final CurrentUserInfo TEST_USER = new CurrentUserInfo(
                1L, "PATIENT", Set.of("PATIENT"), 100L, null, null, null, "default", 0L, 0L);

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
                    if (request == null || !USER_TOKEN.equals(request.getHeader("Authorization"))) {
                        return null;
                    }
                    return TEST_USER;
                }
            });
        }
    }
}

package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.PatientInternalLoginService;
import com.neusoft.cloudclinic.auth.application.ServiceTokenGuard;
import com.neusoft.cloudclinic.auth.dto.InternalPatientLoginResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import io.jsonwebtoken.Jwts;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InternalPatientAuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        InternalPatientAuthController.class,
        GlobalExceptionHandler.class,
        InternalPatientAuthControllerTest.MissingHeaderAdvice.class
})
class InternalPatientAuthControllerTest {

    private static final String TRACE_ID = "trace-1";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PatientInternalLoginService patientInternalLoginService;

    @MockBean
    private ServiceTokenGuard serviceTokenGuard;

    @Test
    void loginRejectsMissingServiceToken() throws Exception {
        mockMvc.perform(post("/api/auth/internal/patient/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginRejectsWrongAudience() throws Exception {
        when(serviceTokenGuard.requireScope("Bearer wrong-aud-token", "auth.patient.login", TRACE_ID))
                .thenThrow(new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED));

        mockMvc.perform(post("/api/auth/internal/patient/login")
                        .header("Authorization", "Bearer wrong-aud-token")
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_AUTH_REQUIRED"));
    }

    @Test
    void loginRejectsMissingAuthPatientLoginScope() throws Exception {
        when(serviceTokenGuard.requireScope("Bearer no-scope-token", "auth.patient.login", TRACE_ID))
                .thenThrow(new BusinessException(ErrorCode.SERVICE_SCOPE_DENIED));

        mockMvc.perform(post("/api/auth/internal/patient/login")
                        .header("Authorization", "Bearer no-scope-token")
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_SCOPE_DENIED"));
    }

    @Test
    void loginSuccessCallsServiceAndReturnsResult() throws Exception {
        when(serviceTokenGuard.requireScope("Bearer svc-token", "auth.patient.login", TRACE_ID))
                .thenReturn(Jwts.claims().subject("patient-service").build());
        when(patientInternalLoginService.login(any())).thenReturn(response());

        mockMvc.perform(post("/api/auth/internal/patient/login")
                        .header("Authorization", "Bearer svc-token")
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.activeRole").value("PATIENT"));
    }

    @Test
    void createAccountSuccessCallsServiceAndReturnsResult() throws Exception {
        when(serviceTokenGuard.requireScope("Bearer svc-token", "auth.patient.account.create", TRACE_ID))
                .thenReturn(Jwts.claims().subject("patient-service").build());
        when(patientInternalLoginService.createPatientAccount(any()))
                .thenReturn(new com.neusoft.cloudclinic.auth.dto.InternalPatientAccountCreateResponse(
                        200001L, "13900000001", 100L, "PATIENT", "default"));

        mockMvc.perform(post("/api/auth/internal/patient/accounts")
                        .header("Authorization", "Bearer svc-token")
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"authUsername":"13900000001","password":"password","patientId":100,"tenant":"default"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(200001))
                .andExpect(jsonPath("$.data.activeRole").value("PATIENT"));
    }

    private String body() {
        return "{\"authUsername\":\"patient_user\",\"password\":\"pass\",\"patientId\":100}";
    }

    private InternalPatientLoginResponse response() {
        InternalPatientLoginResponse response = new InternalPatientLoginResponse();
        response.setAccessToken("access");
        response.setRefreshToken("refresh");
        response.setTokenType("Bearer");
        response.setExpiresIn(1800);
        response.setActiveRole("PATIENT");
        response.setRoles(Set.of("PATIENT"));
        return response;
    }

    @Order(Ordered.HIGHEST_PRECEDENCE)
    @RestControllerAdvice
    static class MissingHeaderAdvice {
        @ExceptionHandler(MissingRequestHeaderException.class)
        ResponseEntity<Result<Void>> handleMissingRequestHeader() {
            return ResponseEntity.badRequest().body(Result.failure(ErrorCode.VALIDATION_FAILED));
        }
    }
}

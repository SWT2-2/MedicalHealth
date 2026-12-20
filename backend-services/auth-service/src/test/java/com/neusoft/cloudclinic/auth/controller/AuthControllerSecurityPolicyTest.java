package com.neusoft.cloudclinic.auth.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.auth.application.AuthApplicationService;
import com.neusoft.cloudclinic.auth.application.CaptchaService;
import com.neusoft.cloudclinic.auth.dto.SecurityPolicyResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class AuthControllerSecurityPolicyTest {

    @Mock
    private AuthApplicationService authApplicationService;
    @Mock
    private CaptchaService captchaService;

    @Test
    void securityPolicyEndpointReturnsCurrentCapabilityManifest() throws Exception {
        SecurityPolicyResponse policy = new SecurityPolicyResponse(
                Instant.parse("2026-01-02T03:04:05Z").toString(),
                List.of("SENSITIVE_DATA_MASKING", "LOGIN_BRUTE_FORCE_LOCK",
                        "CONTENT_MD5_INTEGRITY", "AES_256_GCM_ENCRYPTION"),
                new SecurityPolicyResponse.LoginLockPolicy(true, 10, 5, "auth:login:fail:{username}"),
                List.of("PHONE", "ID_CARD", "NAME"),
                "MD5",
                "AES-256-GCM");
        when(authApplicationService.securityPolicy()).thenReturn(policy);
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authApplicationService, captchaService))
                .build();

        mockMvc.perform(get("/api/auth/security/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.generatedAt").value("2026-01-02T03:04:05Z"))
                .andExpect(jsonPath("$.data.capabilities[0]").value("SENSITIVE_DATA_MASKING"))
                .andExpect(jsonPath("$.data.loginLock.enabled").value(true))
                .andExpect(jsonPath("$.data.loginLock.maxAttempts").value(10))
                .andExpect(jsonPath("$.data.loginLock.lockMinutes").value(5))
                .andExpect(jsonPath("$.data.loginLock.keyPattern").value("auth:login:fail:{username}"))
                .andExpect(jsonPath("$.data.integrityDigestAlgorithm").value("MD5"))
                .andExpect(jsonPath("$.data.payloadCipherAlgorithm").value("AES-256-GCM"));
    }
}

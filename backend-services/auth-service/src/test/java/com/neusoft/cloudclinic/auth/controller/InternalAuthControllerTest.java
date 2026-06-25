package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.AuthApplicationService;
import com.neusoft.cloudclinic.auth.application.CaptchaService;
import com.neusoft.cloudclinic.auth.application.ServiceTokenGuard;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.TokenVersionValidationResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InternalAuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        InternalAuthController.class,
        GlobalExceptionHandler.class
})
class InternalAuthControllerTest {

    private static final String AUTHORIZATION = "Bearer service-token";
    private static final String TRACE_ID = "trace-1";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ServiceTokenGuard serviceTokenGuard;

    @MockBean
    private AuthApplicationService authApplicationService;

    @MockBean
    private CaptchaService captchaService;

    @Test
    void missingHeaderOnBindRolesReachesGuardInsteadOfMvcRequiredHeaderFailure() throws Exception {
        doThrow(new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED))
                .when(serviceTokenGuard).requireScope(isNull(), eq("auth.account.bind"), isNull());

        mockMvc.perform(put("/api/internal/auth/accounts/1/roles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindRolesJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_AUTH_REQUIRED"));

        verify(serviceTokenGuard).requireScope(null, "auth.account.bind", null);
    }

    @Test
    void missingHeaderOnDisableAccountReachesGuardInsteadOfMvcRequiredHeaderFailure() throws Exception {
        doThrow(new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED))
                .when(serviceTokenGuard).requireScope(isNull(), eq("auth.account.disable"), isNull());

        mockMvc.perform(post("/api/internal/auth/accounts/1/disable")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "reason": "disabled by ops"
                                }
                                """)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_AUTH_REQUIRED"));

        verify(serviceTokenGuard).requireScope(null, "auth.account.disable", null);
    }

    @Test
    void missingHeaderOnReplaceRolePermissionsReachesGuardInsteadOfMvcRequiredHeaderFailure() throws Exception {
        doThrow(new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED))
                .when(serviceTokenGuard).requireScope(isNull(), eq("auth.permission.bind"), isNull());

        mockMvc.perform(put("/api/internal/auth/roles/DOCTOR/permissions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replacePermissionsJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_AUTH_REQUIRED"));

        verify(serviceTokenGuard).requireScope(null, "auth.permission.bind", null);
    }

    @Test
    void bindAccountRolesBindsHeaderPathVariableBodyAndWrapsResult() throws Exception {
        PermissionMutationResponse response = mutationResponse(List.of(42L));
        when(authApplicationService.bindAccountRoles(eq(42L), any(), eq("bind account roles")))
                .thenReturn(response);

        mockMvc.perform(put("/api/internal/auth/accounts/42/roles")
                        .header("Authorization", AUTHORIZATION)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindRolesJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.affectedAccountCount").value(1))
                .andExpect(jsonPath("$.data.affectedAccountIds[0]").value(42));

        verify(serviceTokenGuard).requireScope(AUTHORIZATION, "auth.account.bind", TRACE_ID);
        verify(authApplicationService).bindAccountRoles(eq(42L), any(), eq("bind account roles"));
    }

    @Test
    void disableAccountBindsHeaderPathVariableBodyAndWrapsResult() throws Exception {
        PermissionMutationResponse response = mutationResponse(List.of(42L));
        when(authApplicationService.disableAccount(eq(42L), any())).thenReturn(response);

        mockMvc.perform(post("/api/internal/auth/accounts/42/disable")
                        .header("Authorization", AUTHORIZATION)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "reason": "disabled by ops"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.affectedAccountIds[0]").value(42));

        verify(serviceTokenGuard).requireScope(AUTHORIZATION, "auth.account.disable", TRACE_ID);
        verify(authApplicationService).disableAccount(eq(42L), any());
    }

    @Test
    void replaceRolePermissionsBindsHeaderPathVariableBodyAndWrapsResult() throws Exception {
        PermissionMutationResponse response = mutationResponse(List.of(1L, 2L));
        when(authApplicationService.replaceRolePermissions(eq("DOCTOR"), any())).thenReturn(response);

        mockMvc.perform(put("/api/internal/auth/roles/DOCTOR/permissions")
                        .header("Authorization", AUTHORIZATION)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replacePermissionsJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.affectedAccountCount").value(2));

        verify(serviceTokenGuard).requireScope(AUTHORIZATION, "auth.permission.bind", TRACE_ID);
        verify(authApplicationService).replaceRolePermissions(eq("DOCTOR"), any());
    }

    @Test
    void validateTokenVersionUsesServiceTokenScopeTraceIdAndWrapsResult() throws Exception {
        when(authApplicationService.validateTokenVersion(any()))
                .thenReturn(new TokenVersionValidationResponse(42L, "ACTIVE", 7L, 3L));

        mockMvc.perform(post("/api/internal/auth/token-version/validate")
                        .header("Authorization", AUTHORIZATION)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "accountId": 42,
                                  "activeRole": "DOCTOR",
                                  "tenant": "default",
                                  "permissionsVersion": 7,
                                  "tokenVersion": 3
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.accountId").value(42))
                .andExpect(jsonPath("$.data.permissionsVersion").value(7))
                .andExpect(jsonPath("$.data.tokenVersion").value(3));

        verify(serviceTokenGuard).requireScope(AUTHORIZATION, "auth.token-version.validate", TRACE_ID);
        verify(authApplicationService).validateTokenVersion(any());
    }

    @Test
    void validationFailureUsesResultContractAndDoesNotEnterControllerMethod() throws Exception {
        mockMvc.perform(put("/api/internal/auth/accounts/42/roles")
                        .header("Authorization", AUTHORIZATION)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "roles": [],
                                  "defaultRole": ""
                                }
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(serviceTokenGuard, authApplicationService);
    }

    private PermissionMutationResponse mutationResponse(List<Long> accountIds) {
        PermissionMutationResponse response = new PermissionMutationResponse();
        response.setAffectedAccountIds(accountIds);
        response.setAffectedAccountCount(accountIds.size());
        return response;
    }

    private String bindRolesJson() {
        return json("""
                {
                  "roles": ["DOCTOR"],
                  "defaultRole": "DOCTOR"
                }
                """);
    }

    private String replacePermissionsJson() {
        return json("""
                {
                  "permissionCodes": ["auth.permissions"],
                  "reason": "replace"
                }
                """);
    }

    private String json(String value) {
        return value;
    }
}

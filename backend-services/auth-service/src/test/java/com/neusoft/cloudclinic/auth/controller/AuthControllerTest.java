package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.AuthApplicationService;
import com.neusoft.cloudclinic.auth.application.CaptchaService;
import com.neusoft.cloudclinic.auth.dto.CurrentUserResponse;
import com.neusoft.cloudclinic.auth.dto.LoginRequest;
import com.neusoft.cloudclinic.auth.dto.LoginResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionResponse;
import com.neusoft.cloudclinic.auth.dto.RefreshResponse;
import com.neusoft.cloudclinic.auth.dto.RoleDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleResponse;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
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
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        AuthController.class,
        GlobalExceptionHandler.class,
        AuthControllerTest.CurrentUserResolverConfig.class
})
class AuthControllerTest {

    private static final String USER_TOKEN = "Bearer user-token";
    private static final String ADMIN_TOKEN = "Bearer admin-token";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AuthApplicationService authApplicationService;

    @MockBean
    private CaptchaService captchaService;

    @Test
    void loginEndpointBindsPostBodyValidatesAndWrapsResult() throws Exception {
        LoginResponse response = new LoginResponse();
        response.setAccessToken("access");
        response.setRefreshToken("refresh");
        response.setTokenType("Bearer");
        response.setExpiresIn(3600);
        response.setActiveRole("DOCTOR");
        response.setRoles(Set.of("DOCTOR"));
        when(authApplicationService.login(any())).thenReturn(response);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "username": "doctor",
                                  "password": "pass",
                                  "loginType": "STAFF",
                                  "activeRole": "DOCTOR",
                                  "tenant": "default",
                                  "captcha": "7K4D"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.accessToken").value("access"))
                .andExpect(jsonPath("$.data.activeRole").value("DOCTOR"));

        ArgumentCaptor<LoginRequest> requestCaptor = ArgumentCaptor.forClass(LoginRequest.class);
        verify(authApplicationService).login(requestCaptor.capture());
        assertThat(requestCaptor.getValue().getLoginType()).isEqualTo("STAFF");
        assertThat(requestCaptor.getValue().getActiveRole()).isEqualTo("DOCTOR");
        assertThat(requestCaptor.getValue().getTenant()).isEqualTo("default");
        assertThat(requestCaptor.getValue().getCaptcha()).isEqualTo("7K4D");
        mockMvc.perform(get("/api/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(result -> assertThat(result.getResolvedException())
                        .isInstanceOf(HttpRequestMethodNotSupportedException.class));
    }

    @Test
    void loginValidationFailureReturnsResultErrorWithoutCallingApplication() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "username": "",
                                  "password": ""
                                }
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(authApplicationService);
    }

    @Test
    void refreshEndpointBindsPostBodyAndWrapsResult() throws Exception {
        RefreshResponse response = new RefreshResponse();
        response.setAccessToken("new-access");
        response.setExpiresIn(3600);
        when(authApplicationService.refresh(any())).thenReturn(response);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "refreshToken": "refresh-token"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.accessToken").value("new-access"));

        verify(authApplicationService).refresh(any());
    }

    @Test
    void protectedEndpointsBindCurrentUserAndWrapResults() throws Exception {
        SwitchRoleResponse switchResponse = new SwitchRoleResponse();
        switchResponse.setActiveRole("ADMIN");
        CurrentUserResponse currentUserResponse = new CurrentUserResponse();
        currentUserResponse.setAccountId(1L);
        currentUserResponse.setUsername("doctor");
        PermissionResponse permissionResponse = new PermissionResponse();
        permissionResponse.setActiveRole("DOCTOR");
        permissionResponse.setPermissions(List.of("auth.permissions"));

        when(authApplicationService.switchRole(eq(1L), any())).thenReturn(switchResponse);
        when(authApplicationService.me(1L, "DOCTOR")).thenReturn(currentUserResponse);
        when(authApplicationService.permissions(1L, "DOCTOR")).thenReturn(permissionResponse);

        mockMvc.perform(post("/api/auth/switch-role")
                        .header("Authorization", USER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "targetRole": "ADMIN"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeRole").value("ADMIN"));

        mockMvc.perform(get("/api/auth/me").header("Authorization", USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("doctor"));

        mockMvc.perform(get("/api/auth/permissions").header("Authorization", USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions[0]").value("auth.permissions"));

        mockMvc.perform(post("/api/auth/logout").header("Authorization", USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"));

        verify(authApplicationService).switchRole(eq(1L), any());
        verify(authApplicationService).me(1L, "DOCTOR");
        verify(authApplicationService).permissions(1L, "DOCTOR");
        verify(authApplicationService).logout(1L);
    }

    @Test
    void protectedEndpointWithoutCurrentUserMapsToAuthRequiredResult() throws Exception {
        mockMvc.perform(post("/api/auth/switch-role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "targetRole": "DOCTOR"
                                }
                                """)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test
    void protectedEndpointValidationFailureUsesGlobalResultContract() throws Exception {
        mockMvc.perform(post("/api/auth/switch-role")
                        .header("Authorization", USER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "targetRole": ""
                                }
                                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void adminPermissionMaintenanceEndpointsRequireAdminAndWrapResults() throws Exception {
        PermissionMutationResponse mutation = new PermissionMutationResponse();
        mutation.setAffectedAccountCount(1);
        mutation.setAffectedAccountIds(List.of(42L));
        when(authApplicationService.listRoleDefinitions())
                .thenReturn(List.of(new RoleDefinitionResponse("DOCTOR", "医生", "医生角色",
                        "BUSINESS", true, List.of("menu.doctor"))));
        when(authApplicationService.listPermissionDefinitions())
                .thenReturn(List.of(new PermissionDefinitionResponse("menu.doctor", "医生菜单",
                        "医生菜单入口", "MENU", null, 20, true)));
        when(authApplicationService.bindAccountRoles(eq(42L), any(), eq("admin bind account roles"), any()))
                .thenReturn(mutation);
        when(authApplicationService.replaceRolePermissions(eq("DOCTOR"), any(), any())).thenReturn(mutation);

        mockMvc.perform(get("/api/auth/admin/roles").header("Authorization", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].roleCode").value("DOCTOR"))
                .andExpect(jsonPath("$.data[0].permissions[0]").value("menu.doctor"));

        mockMvc.perform(get("/api/auth/admin/permissions").header("Authorization", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].permissionCode").value("menu.doctor"));

        mockMvc.perform(put("/api/auth/admin/accounts/42/roles")
                        .header("Authorization", ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "roles": ["DOCTOR"],
                                  "defaultRole": "DOCTOR",
                                  "staffId": 301,
                                  "tenant": "default"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.affectedAccountIds[0]").value(42));

        mockMvc.perform(put("/api/auth/admin/roles/DOCTOR/permissions")
                        .header("Authorization", ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("""
                                {
                                  "permissionCodes": ["menu.doctor"],
                                  "reason": "admin console"
                                }
                                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.affectedAccountCount").value(1));

        mockMvc.perform(get("/api/auth/admin/roles").header("Authorization", USER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(authApplicationService).listRoleDefinitions();
        verify(authApplicationService).listPermissionDefinitions();
        verify(authApplicationService).bindAccountRoles(eq(42L), any(), eq("admin bind account roles"), any());
        verify(authApplicationService).replaceRolePermissions(eq("DOCTOR"), any(), any());
    }

    private String json(String value) {
        return value;
    }

    @TestConfiguration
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
                    if (ADMIN_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null,
                                10L, 20L, 30L, "default", 0L, 0L);
                    }
                    if (USER_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null,
                                10L, 20L, 30L, "default", 0L, 0L);
                    }
                    return null;
                }
            });
        }
    }
}

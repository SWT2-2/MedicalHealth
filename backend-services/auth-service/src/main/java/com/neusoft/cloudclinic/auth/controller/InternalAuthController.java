package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.AuthApplicationService;
import com.neusoft.cloudclinic.auth.application.CaptchaService;
import com.neusoft.cloudclinic.auth.application.ServiceTokenGuard;
import com.neusoft.cloudclinic.auth.dto.BindAccountRolesRequest;
import com.neusoft.cloudclinic.auth.dto.CreateStaffAccountRequest;
import com.neusoft.cloudclinic.auth.dto.CreateStaffAccountResponse;
import com.neusoft.cloudclinic.auth.dto.DisableAccountRequest;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.ReplaceRolePermissionsRequest;
import com.neusoft.cloudclinic.auth.dto.TokenVersionValidationResponse;
import com.neusoft.cloudclinic.auth.dto.ValidateTokenVersionRequest;
import com.neusoft.cloudclinic.auth.dto.VerifyCaptchaRequest;
import com.neusoft.cloudclinic.common.api.Result;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/auth")
public class InternalAuthController {

    private final ServiceTokenGuard serviceTokenGuard;
    private final AuthApplicationService authApplicationService;
    private final CaptchaService captchaService;

    public InternalAuthController(ServiceTokenGuard serviceTokenGuard,
            AuthApplicationService authApplicationService,
            CaptchaService captchaService) {
        this.serviceTokenGuard = serviceTokenGuard;
        this.authApplicationService = authApplicationService;
        this.captchaService = captchaService;
    }

    @PostMapping("/captcha/verify")
    public Result<Void> verifyCaptcha(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @RequestBody @Valid VerifyCaptchaRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.captcha.verify", traceId);
        captchaService.verify(request.getCaptchaId(), request.getCaptcha());
        return Result.success(null);
    }

    @PostMapping("/staff/accounts")
    public Result<CreateStaffAccountResponse> createStaffAccount(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @RequestBody @Valid CreateStaffAccountRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.account.create", traceId);
        return Result.success(authApplicationService.createStaffAccount(request));
    }

    @PutMapping("/accounts/{accountId}/roles")
    public Result<PermissionMutationResponse> bindAccountRoles(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @PathVariable Long accountId,
            @RequestBody @Valid BindAccountRolesRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.account.bind", traceId);
        return Result.success(authApplicationService.bindAccountRoles(accountId, request, "bind account roles"));
    }

    @PostMapping("/accounts/{accountId}/disable")
    public Result<PermissionMutationResponse> disableAccount(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @PathVariable Long accountId,
            @RequestBody @Valid DisableAccountRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.account.disable", traceId);
        return Result.success(authApplicationService.disableAccount(accountId, request));
    }

    @PutMapping("/roles/{roleCode}/permissions")
    public Result<PermissionMutationResponse> replaceRolePermissions(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @PathVariable String roleCode,
            @RequestBody @Valid ReplaceRolePermissionsRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.permission.bind", traceId);
        return Result.success(authApplicationService.replaceRolePermissions(roleCode, request));
    }

    @PostMapping("/token-version/validate")
    public Result<TokenVersionValidationResponse> validateTokenVersion(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId,
            @RequestBody @Valid ValidateTokenVersionRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.token-version.validate", traceId);
        return Result.success(authApplicationService.validateTokenVersion(request));
    }
}

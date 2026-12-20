package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.AuthApplicationService;
import com.neusoft.cloudclinic.auth.application.CaptchaService;
import com.neusoft.cloudclinic.auth.dto.BindAccountRolesRequest;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.dto.CurrentUserResponse;
import com.neusoft.cloudclinic.auth.dto.LoginRequest;
import com.neusoft.cloudclinic.auth.dto.LoginResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionResponse;
import com.neusoft.cloudclinic.auth.dto.RefreshRequest;
import com.neusoft.cloudclinic.auth.dto.RefreshResponse;
import com.neusoft.cloudclinic.auth.dto.ReplaceRolePermissionsRequest;
import com.neusoft.cloudclinic.auth.dto.RoleDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.SecurityPolicyResponse;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleRequest;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthApplicationService authApplicationService;
    private final CaptchaService captchaService;

    public AuthController(AuthApplicationService authApplicationService, CaptchaService captchaService) {
        this.authApplicationService = authApplicationService;
        this.captchaService = captchaService;
    }

    @GetMapping("/captcha")
    public Result<CaptchaChallengeResponse> captcha() {
        return Result.success(captchaService.createChallenge());
    }

    @PostMapping("/login")
    public Result<LoginResponse> login(@RequestBody @Valid LoginRequest request) {
        return Result.success(authApplicationService.login(request));
    }

    @PostMapping("/switch-role")
    public Result<SwitchRoleResponse> switchRole(@CurrentUser CurrentUserInfo currentUser,
            @RequestBody @Valid SwitchRoleRequest request) {
        CurrentUserInfo user = requireCurrentUser(currentUser);
        return Result.success(authApplicationService.switchRole(user.getAccountId(), request));
    }

    @PostMapping("/refresh")
    public Result<RefreshResponse> refresh(@RequestBody @Valid RefreshRequest request) {
        return Result.success(authApplicationService.refresh(request));
    }

    @PostMapping("/logout")
    public Result<Void> logout(@CurrentUser CurrentUserInfo currentUser) {
        CurrentUserInfo user = requireCurrentUser(currentUser);
        authApplicationService.logout(user.getAccountId());
        return Result.success(null);
    }

    @GetMapping("/me")
    public Result<CurrentUserResponse> me(@CurrentUser CurrentUserInfo currentUser) {
        CurrentUserInfo user = requireCurrentUser(currentUser);
        return Result.success(authApplicationService.me(user.getAccountId(), user.getActiveRole()));
    }

    @GetMapping("/permissions")
    public Result<PermissionResponse> permissions(@CurrentUser CurrentUserInfo currentUser) {
        CurrentUserInfo user = requireCurrentUser(currentUser);
        return Result.success(authApplicationService.permissions(user.getAccountId(), user.getActiveRole()));
    }

    @GetMapping("/security/policy")
    public Result<SecurityPolicyResponse> securityPolicy() {
        return Result.success(authApplicationService.securityPolicy());
    }

    @GetMapping("/admin/roles")
    public Result<List<RoleDefinitionResponse>> adminRoles(@CurrentUser CurrentUserInfo currentUser) {
        requireAdmin(currentUser);
        return Result.success(authApplicationService.listRoleDefinitions());
    }

    @GetMapping("/admin/permissions")
    public Result<List<PermissionDefinitionResponse>> adminPermissions(@CurrentUser CurrentUserInfo currentUser) {
        requireAdmin(currentUser);
        return Result.success(authApplicationService.listPermissionDefinitions());
    }

    @PutMapping("/admin/accounts/{accountId}/roles")
    public Result<PermissionMutationResponse> adminBindAccountRoles(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long accountId, @RequestBody @Valid BindAccountRolesRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        requireAdmin(currentUser);
        return Result.success(authApplicationService.bindAccountRoles(accountId, request,
                StringUtils.hasText(request.getReason()) ? request.getReason() : "admin bind account roles",
                idempotencyKey));
    }

    @PutMapping("/admin/roles/{roleCode}/permissions")
    public Result<PermissionMutationResponse> adminReplaceRolePermissions(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String roleCode, @RequestBody @Valid ReplaceRolePermissionsRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        requireAdmin(currentUser);
        return Result.success(authApplicationService.replaceRolePermissions(roleCode, request, idempotencyKey));
    }

    private CurrentUserInfo requireCurrentUser(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return currentUser;
    }

    private CurrentUserInfo requireAdmin(CurrentUserInfo currentUser) {
        CurrentUserInfo user = requireCurrentUser(currentUser);
        if (!"ADMIN".equals(user.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return user;
    }
}

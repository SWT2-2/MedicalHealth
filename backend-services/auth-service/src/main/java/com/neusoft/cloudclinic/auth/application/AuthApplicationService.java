package com.neusoft.cloudclinic.auth.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.PermissionDefinition;
import com.neusoft.cloudclinic.auth.domain.RefreshToken;
import com.neusoft.cloudclinic.auth.domain.RoleDefinition;
import com.neusoft.cloudclinic.auth.domain.RolePermissionBinding;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.dto.BindAccountRolesRequest;
import com.neusoft.cloudclinic.auth.dto.CreateStaffAccountRequest;
import com.neusoft.cloudclinic.auth.dto.CreateStaffAccountResponse;
import com.neusoft.cloudclinic.auth.dto.CurrentUserResponse;
import com.neusoft.cloudclinic.auth.dto.DisableAccountRequest;
import com.neusoft.cloudclinic.auth.dto.LoginRequest;
import com.neusoft.cloudclinic.auth.dto.LoginResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionResponse;
import com.neusoft.cloudclinic.auth.dto.RefreshRequest;
import com.neusoft.cloudclinic.auth.dto.RefreshResponse;
import com.neusoft.cloudclinic.auth.dto.RoleDefinitionResponse;
import com.neusoft.cloudclinic.auth.dto.ReplaceRolePermissionsRequest;
import com.neusoft.cloudclinic.auth.dto.SecurityPolicyResponse;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleRequest;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleResponse;
import com.neusoft.cloudclinic.auth.dto.TokenVersionValidationResponse;
import com.neusoft.cloudclinic.auth.dto.ValidateTokenVersionRequest;
import com.neusoft.cloudclinic.auth.event.PermissionChangedEventPayload;
import com.neusoft.cloudclinic.auth.repository.PermissionDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RefreshTokenRepository;
import com.neusoft.cloudclinic.auth.repository.RoleDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RolePermissionBindingRepository;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.AccountAuthCacheSnapshot;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.event.EventEnvelope;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import com.neusoft.cloudclinic.common.security.AesGcmPayloadCipher;
import com.neusoft.cloudclinic.common.util.ContentDigestUtil;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuthApplicationService {

    private static final String TOKEN_TYPE = "Bearer";
    private static final String PERMISSION_CHANGED_EVENT = "PermissionChangedEvent";
    private static final String LOGIN_TYPE_STAFF = "STAFF";
    private static final String LOGIN_TYPE_PATIENT = "PATIENT";
    private static final String PATIENT_ROLE = "PATIENT";

    private final UserAccountRepository userAccountRepository;
    private final RoleDefinitionRepository roleDefinitionRepository;
    private final PermissionDefinitionRepository permissionDefinitionRepository;
    private final RolePermissionBindingRepository rolePermissionBindingRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final CaptchaService captchaService;
    private final IdempotencyService idempotencyService;
    private final LoginAttemptService loginAttemptService;
    private final AuthCacheService authCacheService;
    private final LoginLockService loginLockService;

    public AuthApplicationService(UserAccountRepository userAccountRepository,
            RoleDefinitionRepository roleDefinitionRepository,
            PermissionDefinitionRepository permissionDefinitionRepository,
            RolePermissionBindingRepository rolePermissionBindingRepository,
            RefreshTokenRepository refreshTokenRepository,
            OutboxEventRepository outboxEventRepository,
            JwtTokenProvider jwtTokenProvider,
            JwtProperties jwtProperties,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            CaptchaService captchaService,
            IdempotencyService idempotencyService,
            LoginAttemptService loginAttemptService) {
        this(userAccountRepository, roleDefinitionRepository, permissionDefinitionRepository,
                rolePermissionBindingRepository, refreshTokenRepository, outboxEventRepository,
                jwtTokenProvider, jwtProperties, passwordEncoder, objectMapper, captchaService,
                idempotencyService, loginAttemptService, AuthCacheService.noop(), LoginLockService.noop());
    }

    public AuthApplicationService(UserAccountRepository userAccountRepository,
            RoleDefinitionRepository roleDefinitionRepository,
            PermissionDefinitionRepository permissionDefinitionRepository,
            RolePermissionBindingRepository rolePermissionBindingRepository,
            RefreshTokenRepository refreshTokenRepository,
            OutboxEventRepository outboxEventRepository,
            JwtTokenProvider jwtTokenProvider,
            JwtProperties jwtProperties,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            CaptchaService captchaService,
            IdempotencyService idempotencyService,
            LoginAttemptService loginAttemptService,
            AuthCacheService authCacheService) {
        this(userAccountRepository, roleDefinitionRepository, permissionDefinitionRepository,
                rolePermissionBindingRepository, refreshTokenRepository, outboxEventRepository,
                jwtTokenProvider, jwtProperties, passwordEncoder, objectMapper, captchaService,
                idempotencyService, loginAttemptService, authCacheService, LoginLockService.noop());
    }

    @Autowired
    public AuthApplicationService(UserAccountRepository userAccountRepository,
            RoleDefinitionRepository roleDefinitionRepository,
            PermissionDefinitionRepository permissionDefinitionRepository,
            RolePermissionBindingRepository rolePermissionBindingRepository,
            RefreshTokenRepository refreshTokenRepository,
            OutboxEventRepository outboxEventRepository,
            JwtTokenProvider jwtTokenProvider,
            JwtProperties jwtProperties,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            CaptchaService captchaService,
            IdempotencyService idempotencyService,
            LoginAttemptService loginAttemptService,
            AuthCacheService authCacheService,
            LoginLockService loginLockService) {
        this.userAccountRepository = userAccountRepository;
        this.roleDefinitionRepository = roleDefinitionRepository;
        this.permissionDefinitionRepository = permissionDefinitionRepository;
        this.rolePermissionBindingRepository = rolePermissionBindingRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtProperties = jwtProperties;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.captchaService = captchaService;
        this.idempotencyService = idempotencyService;
        this.loginAttemptService = loginAttemptService;
        this.authCacheService = authCacheService == null ? AuthCacheService.noop() : authCacheService;
        this.loginLockService = loginLockService == null ? LoginLockService.noop() : loginLockService;
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        captchaService.verify(request.getCaptchaId(), request.getCaptcha());
        if (loginLockService.isLocked(request.getUsername())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "登录失败次数过多，请稍后再试");
        }
        UserAccount account = userAccountRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
        if (!passwordEncoder.matches(request.getPassword(), account.getPasswordHash())) {
            loginAttemptService.registerFailure(account.getAccountId());
            loginLockService.recordFailure(request.getUsername());
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginLockService.reset(request.getUsername());
        loginAttemptService.reset(account.getAccountId());
        ensureActive(account);
        validateLoginTenant(account, request);
        String activeRole = resolveLoginRole(account, request);
        ensureRoleEnabled(activeRole);
        RefreshToken refreshToken = createRefreshToken(account);

        LoginResponse response = new LoginResponse();
        response.setAccessToken(generateAccessToken(account, activeRole));
        response.setRefreshToken(refreshToken.getToken());
        response.setTokenType(TOKEN_TYPE);
        response.setExpiresIn(jwtProperties.getAccessTokenTtlSeconds());
        response.setActiveRole(activeRole);
        response.setRoles(new LinkedHashSet<>(account.getRoles()));
        response.setPermissionsVersion(valueOrZero(account.getPermissionsVersion()));
        response.setTokenVersion(valueOrZero(account.getTokenVersion()));
        return response;
    }

    /**
     * Read-only manifest for {@code GET /api/auth/security/policy}. It reports the capabilities of
     * the shared security utilities and the live login-lock configuration without exposing secrets.
     */
    @Transactional(readOnly = true)
    public SecurityPolicyResponse securityPolicy() {
        return new SecurityPolicyResponse(
                Instant.now().toString(),
                List.of("SENSITIVE_DATA_MASKING", "LOGIN_BRUTE_FORCE_LOCK",
                        "CONTENT_MD5_INTEGRITY", "AES_256_GCM_ENCRYPTION"),
                new SecurityPolicyResponse.LoginLockPolicy(loginLockService.isEnabled(),
                        loginLockService.maxAttempts(), loginLockService.lockMinutes(),
                        loginLockService.keyPattern()),
                List.of("PHONE", "ID_CARD", "NAME"),
                ContentDigestUtil.ALGORITHM,
                AesGcmPayloadCipher.ALGORITHM);
    }

    @Transactional
    public CreateStaffAccountResponse createStaffAccount(CreateStaffAccountRequest request) {
        validateEnabledRoles(request.getRoles());
        if (!request.getRoles().contains(request.getDefaultRole())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "默认角色必须包含在账号角色内");
        }
        String username = request.getUsername().trim();
        if (userAccountRepository.existsByUsername(username)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "院内账号已存在");
        }
        if (request.getStaffId() != null && userAccountRepository.existsByStaffId(request.getStaffId())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工已绑定院内账号");
        }

        UserAccount account = new UserAccount();
        account.setAccountId(nextAccountId());
        account.setUsername(username);
        account.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setDefaultRole(request.getDefaultRole());
        account.setRoles(request.getRoles());
        account.setStaffId(request.getStaffId());
        account.setDepartmentId(request.getDepartmentId());
        account.setProfileId(request.getProfileId());
        account.setTenant(normalizeTenant(request.getTenant()) == null ? "default" : normalizeTenant(request.getTenant()));
        account.setTokenVersion(0L);
        account.setPermissionsVersion(0L);
        userAccountRepository.save(account);
        return new CreateStaffAccountResponse(account.getAccountId(), account.getUsername(),
                new LinkedHashSet<>(account.getRoles()), account.getDefaultRole(), account.getStaffId(),
                account.getDepartmentId(), account.getProfileId(), account.getTenant());
    }

    @Transactional
    public SwitchRoleResponse switchRole(Long accountId, SwitchRoleRequest request) {
        UserAccount account = loadAccount(accountId);
        ensureActive(account);
        account.switchDefaultRole(request.getTargetRole());
        ensureRoleEnabled(request.getTargetRole());
        account.increaseTokenVersion();

        SwitchRoleResponse response = new SwitchRoleResponse();
        response.setAccessToken(generateAccessToken(account, request.getTargetRole()));
        response.setTokenType(TOKEN_TYPE);
        response.setExpiresIn(jwtProperties.getAccessTokenTtlSeconds());
        response.setActiveRole(request.getTargetRole());
        response.setPermissionsVersion(valueOrZero(account.getPermissionsVersion()));
        response.setTokenVersion(valueOrZero(account.getTokenVersion()));
        AfterCommitExecutor.run(() -> authCacheService.evictAccount(accountId));
        return response;
    }

    @Transactional
    public RefreshResponse refresh(RefreshRequest request) {
        RefreshToken oldToken = refreshTokenRepository.findByToken(request.getRefreshToken())
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_REQUIRED));
        if (Boolean.TRUE.equals(oldToken.getRevoked())) {
            throw new BusinessException(ErrorCode.TOKEN_REVOKED);
        }
        if (oldToken.getExpiresAt() == null || !oldToken.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }

        UserAccount account = loadAccount(oldToken.getAccountId());
        ensureActive(account);
        if (!Objects.equals(oldToken.getTokenVersion(), account.getTokenVersion())) {
            throw new BusinessException(ErrorCode.TOKEN_REVOKED);
        }
        oldToken.revoke();
        RefreshToken newToken = createRefreshToken(account);
        String activeRole = resolveDefaultRole(account);
        ensureRoleEnabled(activeRole);

        RefreshResponse response = new RefreshResponse();
        response.setAccessToken(generateAccessToken(account, activeRole));
        response.setRefreshToken(newToken.getToken());
        response.setTokenType(TOKEN_TYPE);
        response.setExpiresIn(jwtProperties.getAccessTokenTtlSeconds());
        response.setActiveRole(activeRole);
        response.setPermissionsVersion(valueOrZero(account.getPermissionsVersion()));
        response.setTokenVersion(valueOrZero(account.getTokenVersion()));
        return response;
    }

    @Transactional
    public void logout(Long accountId) {
        UserAccount account = loadAccount(accountId);
        account.increaseTokenVersion();
        revokeActiveRefreshTokens(accountId);
        AfterCommitExecutor.run(() -> authCacheService.evictAccount(accountId));
    }

    @Transactional(readOnly = true)
    public CurrentUserResponse me(Long accountId, String activeRole) {
        UserAccount account = loadAccount(accountId);
        CurrentUserResponse response = new CurrentUserResponse();
        response.setAccountId(account.getAccountId());
        response.setUsername(account.getUsername());
        response.setActiveRole(activeRole);
        response.setRoles(new LinkedHashSet<>(account.getRoles()));
        response.setPatientId(account.getPatientId());
        response.setStaffId(account.getStaffId());
        response.setDepartmentId(account.getDepartmentId());
        response.setProfileId(account.getProfileId());
        response.setTenant(account.getTenant());
        response.setAccountStatus(account.getAccountStatus() == null ? null : account.getAccountStatus().name());
        response.setPermissionsVersion(valueOrZero(account.getPermissionsVersion()));
        response.setTokenVersion(valueOrZero(account.getTokenVersion()));
        return response;
    }

    @Transactional(readOnly = true)
    public PermissionResponse permissions(Long accountId, String activeRole) {
        UserAccount account = loadAccount(accountId);
        ensureActive(account);
        if (!account.hasRole(activeRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        PermissionResponse response = new PermissionResponse();
        response.setActiveRole(activeRole);
        response.setPermissions(resolveEnabledPermissions(activeRole));
        response.setPermissionsVersion(valueOrZero(account.getPermissionsVersion()));
        return response;
    }

    @Transactional(readOnly = true)
    public List<RoleDefinitionResponse> listRoleDefinitions() {
        return roleDefinitionRepository.findAll().stream()
                .sorted(Comparator.comparing(RoleDefinition::getRoleCode))
                .map(role -> new RoleDefinitionResponse(
                        role.getRoleCode(),
                        role.getRoleName(),
                        role.getDescription(),
                        role.getRoleType() == null ? null : role.getRoleType().name(),
                        role.isEnabled(),
                        resolveEnabledPermissions(role.getRoleCode())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionDefinitionResponse> listPermissionDefinitions() {
        return permissionDefinitionRepository.findAll().stream()
                .sorted(Comparator.comparing(PermissionDefinition::getPermissionCode))
                .map(permission -> new PermissionDefinitionResponse(
                        permission.getPermissionCode(),
                        permission.getPermissionName(),
                        permission.getDescription(),
                        permission.getPermissionType() == null ? null : permission.getPermissionType().name(),
                        permission.getParentCode(),
                        permission.getSortOrder(),
                        permission.isEnabled()))
                .toList();
    }

    @Transactional(readOnly = true)
    public TokenVersionValidationResponse validateTokenVersion(ValidateTokenVersionRequest request) {
        AccountAuthCacheSnapshot snapshot = authCacheService.getAccountSnapshot(request.accountId());
        if (snapshot != null) {
            if (!"ACTIVE".equals(snapshot.accountStatus())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT);
            }
            if (snapshot.roles() == null || !snapshot.roles().contains(request.activeRole())
                    || !Objects.equals(snapshot.tenant(), request.tenant())) {
                throw new BusinessException(ErrorCode.AUTH_REQUIRED);
            }
            if (request.tokenVersion() < snapshot.tokenVersion()) {
                throw new BusinessException(ErrorCode.TOKEN_REVOKED);
            }
            if (request.permissionsVersion() < snapshot.permissionsVersion()) {
                throw new BusinessException(ErrorCode.PERMISSION_VERSION_EXPIRED);
            }
            return new TokenVersionValidationResponse(snapshot.accountId(), snapshot.accountStatus(),
                    snapshot.permissionsVersion(), snapshot.tokenVersion());
        }
        UserAccount account = userAccountRepository.findByAccountId(request.accountId())
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_REQUIRED));
        authCacheService.putAccountSnapshot(toAccountSnapshot(account));
        ensureActive(account);
        if (!account.hasRole(request.activeRole()) || !Objects.equals(account.getTenant(), request.tenant())) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        long currentTokenVersion = valueOrZero(account.getTokenVersion());
        long currentPermissionsVersion = valueOrZero(account.getPermissionsVersion());
        if (request.tokenVersion() < currentTokenVersion) {
            throw new BusinessException(ErrorCode.TOKEN_REVOKED);
        }
        if (request.permissionsVersion() < currentPermissionsVersion) {
            throw new BusinessException(ErrorCode.PERMISSION_VERSION_EXPIRED);
        }
        return new TokenVersionValidationResponse(account.getAccountId(), account.getAccountStatus().name(),
                currentPermissionsVersion, currentTokenVersion);
    }

    @Transactional
    public PermissionMutationResponse bindAccountRoles(Long accountId,
            BindAccountRolesRequest request, String reason, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AUTH_ACCOUNT_ROLES_BIND",
                "account:" + accountId, request, PermissionMutationResponse.class,
                () -> bindAccountRoles(accountId, request, reason));
    }

    @Transactional
    public PermissionMutationResponse bindAccountRoles(Long accountId,
            BindAccountRolesRequest request, String reason) {
        UserAccount account = loadAccount(accountId);
        validateEnabledRoles(request.getRoles());
        if (!request.getRoles().contains(request.getDefaultRole())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }

        Set<String> oldRoles = new HashSet<>(account.getRoles());
        String oldDefaultRole = account.getDefaultRole();
        boolean rolesChanged = !oldRoles.equals(request.getRoles());
        boolean defaultRoleChanged = !Objects.equals(oldDefaultRole, request.getDefaultRole());
        // This is a PUT-style full identity update: an explicit null clears the previous binding
        // (the admin UI relies on null to remove a stale staff/profile binding).
        Long nextPatientId = request.getPatientId();
        Long nextStaffId = request.getStaffId();
        Long nextDepartmentId = request.getDepartmentId();
        Long nextProfileId = request.getProfileId();
        String requestedTenant = normalizeTenant(request.getTenant());
        String nextTenant = requestedTenant != null ? requestedTenant
                : (normalizeTenant(account.getTenant()) != null ? normalizeTenant(account.getTenant()) : "default");

        boolean identityChanged = !Objects.equals(account.getPatientId(), nextPatientId)
                || !Objects.equals(account.getStaffId(), nextStaffId)
                || !Objects.equals(account.getDepartmentId(), nextDepartmentId)
                || !Objects.equals(account.getProfileId(), nextProfileId)
                || !Objects.equals(account.getTenant(), nextTenant);
        boolean accountChanged = rolesChanged || defaultRoleChanged || identityChanged;

        if (accountChanged) {
            account.setRoles(request.getRoles());
            account.setDefaultRole(request.getDefaultRole());
            account.setPatientId(nextPatientId);
            account.setStaffId(nextStaffId);
            account.setDepartmentId(nextDepartmentId);
            account.setProfileId(nextProfileId);
            account.setTenant(nextTenant);
            account.increaseTokenVersion();
            revokeActiveRefreshTokens(account.getAccountId());
        }
        if (rolesChanged || defaultRoleChanged) {
            long oldVersion = valueOrZero(account.getPermissionsVersion());
            long newVersion = account.increasePermissionsVersion();
            publishPermissionChanged(account, request.getRoles(), oldVersion, newVersion, reason);
        }
        if (accountChanged) {
            AfterCommitExecutor.run(() -> authCacheService.evictAccount(account.getAccountId()));
        }
        return mutationResponse(List.of(account.getAccountId()));
    }

    @Transactional
    public PermissionMutationResponse disableAccount(Long accountId, DisableAccountRequest request) {
        UserAccount account = loadAccount(accountId);
        long oldVersion = valueOrZero(account.getPermissionsVersion());
        account.disable();
        account.increaseTokenVersion();
        long newVersion = account.increasePermissionsVersion();
        revokeActiveRefreshTokens(account.getAccountId());
        publishPermissionChanged(account, account.getRoles(), oldVersion, newVersion, request.getReason());
        AfterCommitExecutor.run(() -> authCacheService.evictAccount(account.getAccountId()));
        return mutationResponse(List.of(account.getAccountId()));
    }

    @Transactional
    public PermissionMutationResponse replaceRolePermissions(String roleCode,
            ReplaceRolePermissionsRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "AUTH_ROLE_PERMISSIONS_REPLACE",
                "role:" + roleCode, request, PermissionMutationResponse.class,
                () -> replaceRolePermissions(roleCode, request));
    }

    @Transactional
    public PermissionMutationResponse replaceRolePermissions(String roleCode,
            ReplaceRolePermissionsRequest request) {
        ensureRoleEnabled(roleCode);
        validateEnabledPermissions(request.getPermissionCodes());

        Set<String> existing = rolePermissionBindingRepository.findByRoleCode(roleCode).stream()
                .map(RolePermissionBinding::getPermissionCode)
                .collect(Collectors.toSet());
        if (existing.equals(request.getPermissionCodes())) {
            return mutationResponse(List.of());
        }

        rolePermissionBindingRepository.deleteByRoleCode(roleCode);
        rolePermissionBindingRepository.flush();
        for (String permissionCode : request.getPermissionCodes()) {
            RolePermissionBinding binding = new RolePermissionBinding();
            binding.setRoleCode(roleCode);
            binding.setPermissionCode(permissionCode);
            rolePermissionBindingRepository.save(binding);
        }

        List<UserAccount> accounts = userAccountRepository.findByRoleCode(roleCode);
        List<Long> affectedIds = new ArrayList<>();
        for (UserAccount account : accounts) {
            long oldVersion = valueOrZero(account.getPermissionsVersion());
            long newVersion = account.increasePermissionsVersion();
            publishPermissionChanged(account, Set.of(roleCode), oldVersion, newVersion, request.getReason());
            affectedIds.add(account.getAccountId());
        }
        AfterCommitExecutor.run(() -> {
            authCacheService.evictRolePermissions(roleCode);
            authCacheService.evictAccounts(affectedIds);
        });
        return mutationResponse(affectedIds);
    }

    private UserAccount loadAccount(Long accountId) {
        return userAccountRepository.findByAccountId(accountId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private List<String> resolveEnabledPermissions(Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return List.of();
        }
        List<RolePermissionBinding> bindings = rolePermissionBindingRepository.findByRoleCodeIn(roleCodes);
        Set<String> permissionCodes = bindings.stream()
                .map(RolePermissionBinding::getPermissionCode)
                .collect(Collectors.toSet());
        if (permissionCodes.isEmpty()) {
            return List.of();
        }
        return permissionDefinitionRepository.findByPermissionCodeIn(permissionCodes).stream()
                .filter(PermissionDefinition::isEnabled)
                .map(PermissionDefinition::getPermissionCode)
                .sorted()
                .toList();
    }

    private List<String> resolveEnabledPermissions(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return List.of();
        }
        List<String> cached = authCacheService.getRolePermissions(roleCode);
        if (cached != null) {
            return cached;
        }
        List<String> resolved = resolveEnabledPermissions(Set.of(roleCode));
        authCacheService.putRolePermissions(roleCode, resolved);
        return resolved;
    }

    private AccountAuthCacheSnapshot toAccountSnapshot(UserAccount account) {
        return new AccountAuthCacheSnapshot(
                account.getAccountId(),
                account.getAccountStatus() == null ? null : account.getAccountStatus().name(),
                account.getTenant(),
                account.getRoles() == null ? Set.of() : new LinkedHashSet<>(account.getRoles()),
                valueOrZero(account.getTokenVersion()),
                valueOrZero(account.getPermissionsVersion()));
    }

    private String generateAccessToken(UserAccount account, String activeRole) {
        return jwtTokenProvider.generateAccessToken(account.getAccountId(), activeRole,
                new LinkedHashSet<>(account.getRoles()), account.getPatientId(), account.getStaffId(),
                account.getDepartmentId(), account.getProfileId(), account.getTenant(),
                valueOrZero(account.getPermissionsVersion()), valueOrZero(account.getTokenVersion()));
    }

    private RefreshToken createRefreshToken(UserAccount account) {
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setAccountId(account.getAccountId());
        refreshToken.setToken(UUID.randomUUID().toString());
        refreshToken.setExpiresAt(LocalDateTime.now().plusSeconds(jwtProperties.getRefreshTokenTtlSeconds()));
        refreshToken.setRevoked(false);
        refreshToken.setTokenVersion(valueOrZero(account.getTokenVersion()));
        return refreshTokenRepository.save(refreshToken);
    }

    private Long nextAccountId() {
        long candidate = 300000L + Math.abs(UUID.randomUUID().getMostSignificantBits() % 700000000L);
        while (userAccountRepository.existsByAccountId(candidate)) {
            candidate = 300000L + Math.abs(UUID.randomUUID().getMostSignificantBits() % 700000000L);
        }
        return candidate;
    }

    private void publishPermissionChanged(UserAccount account, Set<String> affectedRoles,
            long oldVersion, long newVersion, String reason) {
        String eventId = UUID.randomUUID().toString();
        int aggregateVersion = newVersion > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) newVersion;
        PermissionChangedEventPayload payload = new PermissionChangedEventPayload(
                account.getAccountId(), new LinkedHashSet<>(affectedRoles),
                oldVersion, newVersion, reason);
        EventEnvelope<PermissionChangedEventPayload> envelope = new EventEnvelope<>(
                eventId, PERMISSION_CHANGED_EVENT, 1, "auth-service", LocalDateTime.now(),
                null, account.getTenant(), String.valueOf(account.getAccountId()), account.getDefaultRole(),
                "AUTH_PERMISSION", String.valueOf(account.getAccountId()), aggregateVersion,
                eventId, payload);

        OutboxEvent event = new OutboxEvent();
        event.setEventId(eventId);
        event.setEventType(PERMISSION_CHANGED_EVENT);
        event.setEventVersion(1);
        event.setTopic("cloudclinic.auth");
        event.setRoutingKey("auth.permission.changed");
        event.setAggregateType("UserAccount");
        event.setAggregateId(String.valueOf(account.getAccountId()));
        event.setAggregateVersion(aggregateVersion);
        event.setPayloadJson(writeEnvelope(envelope));
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        outboxEventRepository.save(event);
    }

    private String writeEnvelope(EventEnvelope<PermissionChangedEventPayload> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "PermissionChangedEvent 序列化失败");
        }
    }

    private void ensureActive(UserAccount account) {
        if (account.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private String resolveDefaultRole(UserAccount account) {
        if (account.getDefaultRole() != null && account.hasRole(account.getDefaultRole())) {
            return account.getDefaultRole();
        }
        return account.getRoles().stream()
                .sorted()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT));
    }

    private String resolveLoginRole(UserAccount account, LoginRequest request) {
        String requestedRole = normalize(request.getActiveRole());
        String activeRole = requestedRole == null ? resolveDefaultRole(account) : requestedRole;
        if (!account.hasRole(activeRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        String loginType = normalize(request.getLoginType());
        if (loginType == null) {
            return activeRole;
        }
        if (LOGIN_TYPE_PATIENT.equals(loginType)) {
            if (!PATIENT_ROLE.equals(activeRole) || account.getPatientId() == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            return activeRole;
        }
        if (LOGIN_TYPE_STAFF.equals(loginType)) {
            if (PATIENT_ROLE.equals(activeRole)) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            return activeRole;
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "loginType must be STAFF or PATIENT");
    }

    private void validateLoginTenant(UserAccount account, LoginRequest request) {
        String requestedTenant = normalizeTenant(request.getTenant());
        if (requestedTenant != null && !Objects.equals(account.getTenant(), requestedTenant)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeTenant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void ensureRoleEnabled(String roleCode) {
        RoleDefinition role = roleDefinitionRepository.findByRoleCode(roleCode)
                .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT));
        if (!role.isEnabled()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private void validateEnabledRoles(Set<String> roleCodes) {
        List<RoleDefinition> roles = roleDefinitionRepository.findByRoleCodeIn(roleCodes);
        Set<String> enabledRoleCodes = roles.stream()
                .filter(RoleDefinition::isEnabled)
                .map(RoleDefinition::getRoleCode)
                .collect(Collectors.toSet());
        if (!enabledRoleCodes.containsAll(roleCodes)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private void validateEnabledPermissions(Set<String> permissionCodes) {
        List<PermissionDefinition> permissions =
                permissionDefinitionRepository.findByPermissionCodeIn(permissionCodes);
        Set<String> enabledPermissionCodes = permissions.stream()
                .filter(PermissionDefinition::isEnabled)
                .map(PermissionDefinition::getPermissionCode)
                .collect(Collectors.toSet());
        if (!enabledPermissionCodes.containsAll(permissionCodes)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private void revokeActiveRefreshTokens(Long accountId) {
        List<RefreshToken> tokens = refreshTokenRepository.findByAccountIdAndRevokedFalse(accountId);
        for (RefreshToken token : tokens) {
            token.revoke();
        }
    }

    private PermissionMutationResponse mutationResponse(List<Long> affectedIds) {
        List<Long> sortedIds = affectedIds.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.naturalOrder())
                .toList();
        PermissionMutationResponse response = new PermissionMutationResponse();
        response.setAffectedAccountIds(sortedIds);
        response.setAffectedAccountCount(sortedIds.size());
        return response;
    }

    private long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }
}

package com.neusoft.cloudclinic.auth.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.PermissionDefinition;
import com.neusoft.cloudclinic.auth.domain.PermissionType;
import com.neusoft.cloudclinic.auth.domain.RefreshToken;
import com.neusoft.cloudclinic.auth.domain.RoleDefinition;
import com.neusoft.cloudclinic.auth.domain.RolePermissionBinding;
import com.neusoft.cloudclinic.auth.domain.RoleType;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.dto.BindAccountRolesRequest;
import com.neusoft.cloudclinic.auth.dto.DisableAccountRequest;
import com.neusoft.cloudclinic.auth.dto.LoginRequest;
import com.neusoft.cloudclinic.auth.dto.LoginResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionResponse;
import com.neusoft.cloudclinic.auth.dto.RefreshRequest;
import com.neusoft.cloudclinic.auth.dto.RefreshResponse;
import com.neusoft.cloudclinic.auth.dto.ReplaceRolePermissionsRequest;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleRequest;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleResponse;
import com.neusoft.cloudclinic.auth.dto.ValidateTokenVersionRequest;
import com.neusoft.cloudclinic.auth.event.PermissionChangedEventPayload;
import com.neusoft.cloudclinic.auth.repository.PermissionDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RefreshTokenRepository;
import com.neusoft.cloudclinic.auth.repository.RoleDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RolePermissionBindingRepository;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.event.EventEnvelope;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthApplicationServiceTest {

    @Mock
    private UserAccountRepository userAccountRepository;
    @Mock
    private RoleDefinitionRepository roleDefinitionRepository;
    @Mock
    private PermissionDefinitionRepository permissionDefinitionRepository;
    @Mock
    private RolePermissionBindingRepository rolePermissionBindingRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private CaptchaService captchaService;
    @Mock
    private IdempotencyService idempotencyService;
    @Mock
    private LoginAttemptService loginAttemptService;

    private AuthApplicationService service;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties();
        jwtProperties.setAccessTokenTtlSeconds(1800L);
        jwtProperties.setRefreshTokenTtlSeconds(604800L);
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        service = new AuthApplicationService(userAccountRepository, roleDefinitionRepository,
                permissionDefinitionRepository, rolePermissionBindingRepository, refreshTokenRepository,
                outboxEventRepository, jwtTokenProvider, jwtProperties, passwordEncoder, objectMapper, captchaService,
                idempotencyService, loginAttemptService);
    }

    @Test
    void loginSuccessCreatesRefreshTokenAndAccessToken() {
        UserAccount account = activeAccount();
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong()))
                .thenReturn("access-token");

        LoginResponse response = service.login(request);

        assertThat(response.getAccessToken()).isEqualTo("access-token");
        assertThat(response.getRefreshToken()).isNotBlank();
        assertThat(response.getActiveRole()).isEqualTo("DOCTOR");
    }

    @Test
    void loginSupportsStaffLoginTypeAndRequestedActiveRole() {
        UserAccount account = activeAccount();
        account.setRoles(Set.of("DOCTOR", "ADMIN"));
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");
        request.setLoginType("STAFF");
        request.setActiveRole("ADMIN");
        request.setTenant("default");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("ADMIN")).thenReturn(Optional.of(enabledRole("ADMIN")));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong()))
                .thenReturn("admin-access-token");

        LoginResponse response = service.login(request);

        assertThat(response.getActiveRole()).isEqualTo("ADMIN");
        assertThat(account.getDefaultRole()).isEqualTo("DOCTOR");
        verify(jwtTokenProvider).generateAccessToken(eq(1L), eq("ADMIN"), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong());
    }

    @Test
    void loginRejectsTenantMismatch() {
        UserAccount account = activeAccount();
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");
        request.setLoginType("STAFF");
        request.setTenant("other");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    void loginRejectsUnboundRequestedActiveRole() {
        UserAccount account = activeAccount();
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");
        request.setLoginType("STAFF");
        request.setActiveRole("ADMIN");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    void loginSupportsPatientLoginTypeForPatientRoleOnly() {
        UserAccount account = activeAccount();
        account.setRoles(Set.of("PATIENT", "DOCTOR"));
        account.setPatientId(100L);
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");
        request.setLoginType("PATIENT");
        request.setActiveRole("PATIENT");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong()))
                .thenReturn("patient-access-token");

        LoginResponse response = service.login(request);

        assertThat(response.getActiveRole()).isEqualTo("PATIENT");
        verify(jwtTokenProvider).generateAccessToken(eq(1L), eq("PATIENT"), any(), any(), any(), any(), any(),
                any(), anyLong(), anyLong());
    }

    @Test
    void loginRejectsPatientRoleForStaffLoginType() {
        UserAccount account = activeAccount();
        account.setRoles(Set.of("PATIENT", "DOCTOR"));
        account.setPatientId(100L);
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");
        request.setLoginType("STAFF");
        request.setActiveRole("PATIENT");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verify(refreshTokenRepository, never()).save(any(RefreshToken.class));
    }

    @Test
    void loginPasswordMismatchThrowsInvalidCredentials() {
        UserAccount account = activeAccount();
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("bad");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("bad", "hash")).thenReturn(false);

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void loginDisabledAccountThrowsStateConflict() {
        UserAccount account = activeAccount();
        account.disable();
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword("password");

        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
    }

    @Test
    void switchRoleRequiresBoundAndEnabledRole() {
        UserAccount account = activeAccount();
        account.setRoles(Set.of("DOCTOR", "ADMIN"));
        SwitchRoleRequest request = new SwitchRoleRequest();
        request.setTargetRole("ADMIN");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCode("ADMIN")).thenReturn(Optional.of(enabledRole("ADMIN")));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong()))
                .thenReturn("admin-access");

        SwitchRoleResponse response = service.switchRole(1L, request);

        assertThat(response.getAccessToken()).isEqualTo("admin-access");
        assertThat(response.getActiveRole()).isEqualTo("ADMIN");
        assertThat(account.getDefaultRole()).isEqualTo("ADMIN");
    }

    @Test
    void switchRoleRejectsUnboundRole() {
        UserAccount account = activeAccount();
        SwitchRoleRequest request = new SwitchRoleRequest();
        request.setTargetRole("ADMIN");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.switchRole(1L, request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void refreshRevokesOldTokenAndIssuesReplacement() {
        UserAccount account = activeAccount();
        RefreshToken oldToken = refreshToken("old-refresh", false, LocalDateTime.now().plusHours(1), 0L);
        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("old-refresh");

        when(refreshTokenRepository.findByToken("old-refresh")).thenReturn(Optional.of(oldToken));
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong()))
                .thenReturn("new-access");

        RefreshResponse response = service.refresh(request);

        assertThat(oldToken.getRevoked()).isTrue();
        assertThat(response.getAccessToken()).isEqualTo("new-access");
        assertThat(response.getRefreshToken()).isNotBlank().isNotEqualTo("old-refresh");
    }

    @Test
    void refreshExpiredTokenThrowsTokenExpired() {
        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("expired-refresh");

        when(refreshTokenRepository.findByToken("expired-refresh"))
                .thenReturn(Optional.of(refreshToken("expired-refresh", false, LocalDateTime.now().minusSeconds(1), 0L)));

        assertThatThrownBy(() -> service.refresh(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_EXPIRED);
    }

    @Test
    void refreshRevokedTokenThrowsTokenRevoked() {
        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("revoked-refresh");

        when(refreshTokenRepository.findByToken("revoked-refresh"))
                .thenReturn(Optional.of(refreshToken("revoked-refresh", true, LocalDateTime.now().plusHours(1), 0L)));

        assertThatThrownBy(() -> service.refresh(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REVOKED);
    }

    @Test
    void refreshTokenVersionMismatchThrowsTokenRevoked() {
        UserAccount account = activeAccount();
        account.setTokenVersion(2L);
        RefreshRequest request = new RefreshRequest();
        request.setRefreshToken("old-version-refresh");

        when(refreshTokenRepository.findByToken("old-version-refresh"))
                .thenReturn(Optional.of(refreshToken("old-version-refresh", false, LocalDateTime.now().plusHours(1), 1L)));
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.refresh(request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REVOKED);
    }

    @Test
    void logoutRevokesAllActiveRefreshTokensAndIncreasesTokenVersion() {
        UserAccount account = activeAccount();
        RefreshToken first = refreshToken("first", false, LocalDateTime.now().plusHours(1), 0L);
        RefreshToken second = refreshToken("second", false, LocalDateTime.now().plusHours(1), 0L);

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of(first, second));

        service.logout(account.getAccountId());

        assertThat(first.getRevoked()).isTrue();
        assertThat(second.getRevoked()).isTrue();
        assertThat(account.getTokenVersion()).isEqualTo(1L);
    }

    @Test
    void permissionsReturnEnabledPermissionCodesForActiveRole() {
        UserAccount account = activeAccount();

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(rolePermissionBindingRepository.findByRoleCodeIn(Set.of("DOCTOR")))
                .thenReturn(List.of(binding("DOCTOR", "auth.permissions"), binding("DOCTOR", "auth.me")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.permissions", "auth.me")))
                .thenReturn(List.of(enabledPermission("auth.permissions"), disabledPermission("auth.me")));

        PermissionResponse response = service.permissions(1L, "DOCTOR");

        assertThat(response.getActiveRole()).isEqualTo("DOCTOR");
        assertThat(response.getPermissions()).containsExactly("auth.permissions");
    }

    @Test
    void validateTokenVersionAcceptsCurrentVersions() {
        UserAccount account = activeAccount();
        account.setTokenVersion(3L);
        account.setPermissionsVersion(5L);

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        var response = service.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 5L, 3L));

        assertThat(response.accountId()).isEqualTo(1L);
        assertThat(response.accountStatus()).isEqualTo("ACTIVE");
        assertThat(response.permissionsVersion()).isEqualTo(5L);
        assertThat(response.tokenVersion()).isEqualTo(3L);
    }

    @Test
    void validateTokenVersionRejectsStaleTokenVersion() {
        UserAccount account = activeAccount();
        account.setTokenVersion(3L);

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 0L, 2L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REVOKED);
    }

    @Test
    void validateTokenVersionRejectsStalePermissionsVersion() {
        UserAccount account = activeAccount();
        account.setPermissionsVersion(5L);

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 4L, 0L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PERMISSION_VERSION_EXPIRED);
    }

    @Test
    void validateTokenVersionRejectsRoleOrTenantMismatch() {
        UserAccount account = activeAccount();

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "ADMIN", "default", 0L, 0L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_REQUIRED);

        assertThatThrownBy(() -> service.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "other", 0L, 0L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void bindAccountRolesIdentityOnlyRevokesTokenWithoutPermissionEvent() {
        UserAccount account = activeAccount();
        BindAccountRolesRequest request = new BindAccountRolesRequest();
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setPatientId(100L);

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("DOCTOR"))).thenReturn(List.of(enabledRole("DOCTOR")));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of());

        PermissionMutationResponse response = service.bindAccountRoles(1L, request, "identity changed");

        assertThat(response.getAffectedAccountIds()).containsExactly(1L);
        assertThat(account.getTokenVersion()).isEqualTo(1L);
        assertThat(account.getPermissionsVersion()).isEqualTo(0L);
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void bindAccountRolesRoleChangeRevokesTokensAndWritesPermissionEvent() {
        UserAccount account = activeAccount();
        RefreshToken refreshToken = refreshToken("refresh", false, LocalDateTime.now().plusHours(1), 0L);
        BindAccountRolesRequest request = new BindAccountRolesRequest();
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");
        request.setTenant("default");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("ADMIN"))).thenReturn(List.of(enabledRole("ADMIN")));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of(refreshToken));

        service.bindAccountRoles(1L, request, "role changed");

        assertThat(account.getTokenVersion()).isEqualTo(1L);
        assertThat(account.getPermissionsVersion()).isEqualTo(1L);
        assertThat(refreshToken.getRevoked()).isTrue();
        ArgumentCaptor<OutboxEvent> eventCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(eventCaptor.capture());
        assertPermissionChangedEvent(eventCaptor.getValue(), 1L, Set.of("ADMIN"), 0L, 1L, "role changed");
    }

    @Test
    void bindAccountRolesRejectsDefaultRoleOutsideRoleSet() {
        UserAccount account = activeAccount();
        BindAccountRolesRequest request = new BindAccountRolesRequest();
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("DOCTOR");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("ADMIN"))).thenReturn(List.of(enabledRole("ADMIN")));

        assertThatThrownBy(() -> service.bindAccountRoles(1L, request, "invalid default role"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(account.getRoles()).containsExactly("DOCTOR");
        verify(refreshTokenRepository, never()).findByAccountIdAndRevokedFalse(anyLong());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void bindAccountRolesRejectsMissingRole() {
        UserAccount account = activeAccount();
        BindAccountRolesRequest request = new BindAccountRolesRequest();
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("ADMIN"))).thenReturn(List.of());

        assertThatThrownBy(() -> service.bindAccountRoles(1L, request, "missing role"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(refreshTokenRepository, never()).findByAccountIdAndRevokedFalse(anyLong());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void bindAccountRolesRejectsDisabledRole() {
        UserAccount account = activeAccount();
        BindAccountRolesRequest request = new BindAccountRolesRequest();
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("ADMIN"))).thenReturn(List.of(disabledRole("ADMIN")));

        assertThatThrownBy(() -> service.bindAccountRoles(1L, request, "disabled role"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(refreshTokenRepository, never()).findByAccountIdAndRevokedFalse(anyLong());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void disableAccountRevokesTokensAndWritesPermissionEvent() {
        UserAccount account = activeAccount();
        RefreshToken refreshToken = refreshToken("refresh", false, LocalDateTime.now().plusHours(1), 0L);
        DisableAccountRequest request = new DisableAccountRequest();
        request.setReason("disabled by ops");

        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of(refreshToken));

        PermissionMutationResponse response = service.disableAccount(1L, request);

        assertThat(response.getAffectedAccountIds()).containsExactly(1L);
        assertThat(account.getAccountStatus()).isEqualTo(AccountStatus.DISABLED);
        assertThat(account.getTokenVersion()).isEqualTo(1L);
        assertThat(account.getPermissionsVersion()).isEqualTo(1L);
        assertThat(refreshToken.getRevoked()).isTrue();
        ArgumentCaptor<OutboxEvent> eventCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(eventCaptor.capture());
        assertPermissionChangedEvent(eventCaptor.getValue(), 1L, Set.of("DOCTOR"), 0L, 1L, "disabled by ops");
    }

    @Test
    void replaceRolePermissionsWritesPermissionChangedEvent() {
        UserAccount account = activeAccount();
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.permissions"));
        request.setReason("replace");

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.permissions")))
                .thenReturn(List.of(enabledPermission("auth.permissions")));
        when(rolePermissionBindingRepository.findByRoleCode("DOCTOR")).thenReturn(List.of());
        when(userAccountRepository.findByRoleCode("DOCTOR")).thenReturn(List.of(account));

        PermissionMutationResponse response = service.replaceRolePermissions("DOCTOR", request);

        assertThat(response.getAffectedAccountIds()).containsExactly(1L);
        assertThat(account.getPermissionsVersion()).isEqualTo(1L);
        verify(rolePermissionBindingRepository).flush();
        ArgumentCaptor<OutboxEvent> eventCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(eventCaptor.capture());
        assertPermissionChangedEvent(eventCaptor.getValue(), 1L, Set.of("DOCTOR"), 0L, 1L, "replace");
    }

    @Test
    void adminQueriesReturnRoleAndPermissionDefinitionsWithCurrentBindings() {
        RoleDefinition doctorRole = enabledRole("DOCTOR");
        PermissionDefinition menuPermission = enabledPermission("menu.doctor");
        PermissionDefinition disabledPermission = disabledPermission("auth.disabled");
        when(roleDefinitionRepository.findAll()).thenReturn(List.of(doctorRole));
        when(rolePermissionBindingRepository.findByRoleCodeIn(Set.of("DOCTOR")))
                .thenReturn(List.of(binding("DOCTOR", "menu.doctor"), binding("DOCTOR", "auth.disabled")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("menu.doctor", "auth.disabled")))
                .thenReturn(List.of(menuPermission, disabledPermission));
        when(permissionDefinitionRepository.findAll()).thenReturn(List.of(disabledPermission, menuPermission));

        var roles = service.listRoleDefinitions();
        var permissions = service.listPermissionDefinitions();

        assertThat(roles).hasSize(1);
        assertThat(roles.get(0).roleCode()).isEqualTo("DOCTOR");
        assertThat(roles.get(0).permissions()).containsExactly("menu.doctor");
        assertThat(permissions).extracting("permissionCode")
                .containsExactly("auth.disabled", "menu.doctor");
    }

    @Test
    void replaceRolePermissionsRejectsMissingRole() {
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.permissions"));

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.replaceRolePermissions("DOCTOR", request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(permissionDefinitionRepository, never()).findByPermissionCodeIn(any());
        verify(rolePermissionBindingRepository, never()).deleteByRoleCode(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void replaceRolePermissionsRejectsDisabledRole() {
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.permissions"));

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(disabledRole("DOCTOR")));

        assertThatThrownBy(() -> service.replaceRolePermissions("DOCTOR", request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(permissionDefinitionRepository, never()).findByPermissionCodeIn(any());
        verify(rolePermissionBindingRepository, never()).deleteByRoleCode(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void replaceRolePermissionsRejectsMissingPermission() {
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.missing"));

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.missing"))).thenReturn(List.of());

        assertThatThrownBy(() -> service.replaceRolePermissions("DOCTOR", request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(rolePermissionBindingRepository, never()).deleteByRoleCode(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void replaceRolePermissionsRejectsDisabledPermission() {
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.disabled"));

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.disabled")))
                .thenReturn(List.of(disabledPermission("auth.disabled")));

        assertThatThrownBy(() -> service.replaceRolePermissions("DOCTOR", request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        verify(rolePermissionBindingRepository, never()).deleteByRoleCode(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    @Test
    void replaceRolePermissionsWithUnchangedPermissionSetDoesNotMutateOrPublishEvent() {
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.me", "auth.permissions"));
        request.setReason("unchanged");

        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.me", "auth.permissions")))
                .thenReturn(List.of(enabledPermission("auth.me"), enabledPermission("auth.permissions")));
        when(rolePermissionBindingRepository.findByRoleCode("DOCTOR"))
                .thenReturn(List.of(binding("DOCTOR", "auth.me"), binding("DOCTOR", "auth.permissions")));

        PermissionMutationResponse response = service.replaceRolePermissions("DOCTOR", request);

        assertThat(response.getAffectedAccountIds()).isEmpty();
        assertThat(response.getAffectedAccountCount()).isZero();
        verify(rolePermissionBindingRepository, never()).deleteByRoleCode(anyString());
        verify(rolePermissionBindingRepository, never()).save(any(RolePermissionBinding.class));
        verify(userAccountRepository, never()).findByRoleCode(anyString());
        verify(outboxEventRepository, never()).save(any(OutboxEvent.class));
    }

    private UserAccount activeAccount() {
        UserAccount account = new UserAccount();
        account.setAccountId(1L);
        account.setUsername("doctor_demo");
        account.setPasswordHash("hash");
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setDefaultRole("DOCTOR");
        account.setRoles(Set.of("DOCTOR"));
        account.setTenant("default");
        account.setTokenVersion(0L);
        account.setPermissionsVersion(0L);
        return account;
    }

    private RoleDefinition enabledRole(String roleCode) {
        RoleDefinition role = new RoleDefinition();
        role.setRoleCode(roleCode);
        role.setRoleName(roleCode);
        role.setRoleType(RoleType.BUSINESS);
        role.setEnabled(true);
        return role;
    }

    private RoleDefinition disabledRole(String roleCode) {
        RoleDefinition role = enabledRole(roleCode);
        role.setEnabled(false);
        return role;
    }

    private PermissionDefinition enabledPermission(String permissionCode) {
        PermissionDefinition permission = new PermissionDefinition();
        permission.setPermissionCode(permissionCode);
        permission.setPermissionName(permissionCode);
        permission.setPermissionType(PermissionType.OPERATION);
        permission.setEnabled(true);
        return permission;
    }

    private PermissionDefinition disabledPermission(String permissionCode) {
        PermissionDefinition permission = enabledPermission(permissionCode);
        permission.setEnabled(false);
        return permission;
    }

    private RolePermissionBinding binding(String roleCode, String permissionCode) {
        RolePermissionBinding binding = new RolePermissionBinding();
        binding.setRoleCode(roleCode);
        binding.setPermissionCode(permissionCode);
        return binding;
    }

    private RefreshToken refreshToken(String token, boolean revoked, LocalDateTime expiresAt, Long tokenVersion) {
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setAccountId(1L);
        refreshToken.setToken(token);
        refreshToken.setRevoked(revoked);
        refreshToken.setExpiresAt(expiresAt);
        refreshToken.setTokenVersion(tokenVersion);
        return refreshToken;
    }

    private void assertPermissionChangedEvent(OutboxEvent event, Long accountId, Set<String> affectedRoles,
            long oldVersion, long newVersion, String reason) {
        assertThat(event.getEventId()).isNotBlank();
        assertThat(event.getEventType()).isEqualTo("PermissionChangedEvent");
        assertThat(event.getEventVersion()).isEqualTo(1);
        assertThat(event.getTopic()).isEqualTo("cloudclinic.auth");
        assertThat(event.getRoutingKey()).isEqualTo("auth.permission.changed");
        assertThat(event.getAggregateType()).isEqualTo("UserAccount");
        assertThat(event.getAggregateId()).isEqualTo(String.valueOf(accountId));
        assertThat(event.getAggregateVersion()).isEqualTo((int) newVersion);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.NEW);
        assertThat(event.getRetryCount()).isZero();

        EventEnvelope<PermissionChangedEventPayload> envelope = readPermissionChangedEnvelope(event);
        assertThat(envelope.getEventId()).isEqualTo(event.getEventId());
        assertThat(envelope.getEventType()).isEqualTo("PermissionChangedEvent");
        assertThat(envelope.getEventVersion()).isEqualTo(1);
        assertThat(envelope.getProducer()).isEqualTo("auth-service");
        assertThat(envelope.getOccurredAt()).isNotNull();
        assertThat(envelope.getTenant()).isEqualTo("default");
        assertThat(envelope.getOperatorId()).isEqualTo(String.valueOf(accountId));
        assertThat(envelope.getOperatorRole()).isNotBlank();
        assertThat(envelope.getBusinessType()).isEqualTo("AUTH_PERMISSION");
        assertThat(envelope.getBusinessId()).isEqualTo(String.valueOf(accountId));
        assertThat(envelope.getAggregateVersion()).isEqualTo((int) newVersion);
        assertThat(envelope.getIdempotencyKey()).isEqualTo(event.getEventId());

        PermissionChangedEventPayload payload = envelope.getPayload();
        assertThat(payload.getAccountId()).isEqualTo(accountId);
        assertThat(payload.getAffectedRoles()).containsExactlyInAnyOrderElementsOf(affectedRoles);
        assertThat(payload.getOldPermissionsVersion()).isEqualTo(oldVersion);
        assertThat(payload.getNewPermissionsVersion()).isEqualTo(newVersion);
        assertThat(payload.getReason()).isEqualTo(reason);
    }

    private EventEnvelope<PermissionChangedEventPayload> readPermissionChangedEnvelope(OutboxEvent event) {
        try {
            return objectMapper.readValue(event.getPayloadJson(),
                    new TypeReference<EventEnvelope<PermissionChangedEventPayload>>() {
                    });
        } catch (Exception e) {
            throw new AssertionError("PermissionChangedEvent payload should be a valid envelope", e);
        }
    }
}

package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.RefreshToken;
import com.neusoft.cloudclinic.auth.domain.RoleDefinition;
import com.neusoft.cloudclinic.auth.domain.RoleType;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.dto.LoginRequest;
import com.neusoft.cloudclinic.auth.dto.LoginResponse;
import com.neusoft.cloudclinic.auth.dto.SecurityPolicyResponse;
import com.neusoft.cloudclinic.auth.repository.PermissionDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RefreshTokenRepository;
import com.neusoft.cloudclinic.auth.repository.RoleDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RolePermissionBindingRepository;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthApplicationServiceLoginLockTest {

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
    @Mock
    private LoginLockService loginLockService;

    private AuthApplicationService service;

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties();
        jwtProperties.setAccessTokenTtlSeconds(1800L);
        jwtProperties.setRefreshTokenTtlSeconds(604800L);
        service = new AuthApplicationService(userAccountRepository, roleDefinitionRepository,
                permissionDefinitionRepository, rolePermissionBindingRepository, refreshTokenRepository,
                outboxEventRepository, jwtTokenProvider, jwtProperties, passwordEncoder, new ObjectMapper(),
                captchaService, idempotencyService, loginAttemptService, AuthCacheService.noop(), loginLockService);
    }

    @Test
    void lockedUsernameIsRejectedBeforePasswordVerification() {
        when(loginLockService.isLocked("doctor_demo")).thenReturn(true);

        assertThatThrownBy(() -> service.login(loginRequest("bad")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("登录失败次数过多")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);

        verifyNoInteractions(userAccountRepository, passwordEncoder, loginAttemptService);
    }

    @Test
    void passwordMismatchRecordsFailureInRedisLock() {
        UserAccount account = activeAccount();
        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("bad", "hash")).thenReturn(false);

        assertThatThrownBy(() -> service.login(loginRequest("bad")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);

        verify(loginAttemptService).registerFailure(1L);
        verify(loginLockService).recordFailure("doctor_demo");
    }

    @Test
    void successfulLoginClearsRedisFailureCounter() {
        UserAccount account = activeAccount();
        when(userAccountRepository.findByUsername("doctor_demo")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("password", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong())).thenReturn("access-token");

        LoginResponse response = service.login(loginRequest("password"));

        assertThat(response.getAccessToken()).isEqualTo("access-token");
        System.out.println("[auth-login normal] activeRole=" + response.getActiveRole()
                + " accessToken=" + response.getAccessToken()
                + " refreshToken=" + response.getRefreshToken());
        verify(loginLockService).reset("doctor_demo");
        verify(loginAttemptService).reset(1L);
    }

    @Test
    void securityPolicyReportsLiveCapabilities() {
        when(loginLockService.isEnabled()).thenReturn(true);
        when(loginLockService.maxAttempts()).thenReturn(10);
        when(loginLockService.lockMinutes()).thenReturn(5);
        when(loginLockService.keyPattern()).thenReturn("auth:login:fail:{username}");

        SecurityPolicyResponse policy = service.securityPolicy();

        assertThat(Instant.parse(policy.generatedAt())).isNotNull();
        assertThat(policy.capabilities()).contains("SENSITIVE_DATA_MASKING", "LOGIN_BRUTE_FORCE_LOCK",
                "CONTENT_MD5_INTEGRITY", "AES_256_GCM_ENCRYPTION");
        assertThat(policy.loginLock().enabled()).isTrue();
        assertThat(policy.loginLock().maxAttempts()).isEqualTo(10);
        assertThat(policy.loginLock().lockMinutes()).isEqualTo(5);
        assertThat(policy.maskingRules()).containsExactly("PHONE", "ID_CARD", "NAME");
        assertThat(policy.integrityDigestAlgorithm()).isEqualTo("MD5");
        assertThat(policy.payloadCipherAlgorithm()).isEqualTo("AES-256-GCM");
    }

    private LoginRequest loginRequest(String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername("doctor_demo");
        request.setPassword(password);
        return request;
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
}

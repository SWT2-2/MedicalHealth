package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.PermissionDefinition;
import com.neusoft.cloudclinic.auth.domain.PermissionType;
import com.neusoft.cloudclinic.auth.domain.RoleDefinition;
import com.neusoft.cloudclinic.auth.domain.RolePermissionBinding;
import com.neusoft.cloudclinic.auth.domain.RoleType;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.dto.BindAccountRolesRequest;
import com.neusoft.cloudclinic.auth.dto.DisableAccountRequest;
import com.neusoft.cloudclinic.auth.dto.PermissionMutationResponse;
import com.neusoft.cloudclinic.auth.dto.PermissionResponse;
import com.neusoft.cloudclinic.auth.dto.ReplaceRolePermissionsRequest;
import com.neusoft.cloudclinic.auth.dto.SwitchRoleRequest;
import com.neusoft.cloudclinic.auth.dto.TokenVersionValidationResponse;
import com.neusoft.cloudclinic.auth.dto.ValidateTokenVersionRequest;
import com.neusoft.cloudclinic.auth.repository.PermissionDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RefreshTokenRepository;
import com.neusoft.cloudclinic.auth.repository.RoleDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.RolePermissionBindingRepository;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.cache.AccountAuthCacheSnapshot;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class AuthCacheServiceAndFlowTest {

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
    private AuthCacheService authCacheService;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private AuthApplicationService authApplicationService;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties();
        jwtProperties.setAccessTokenTtlSeconds(1800L);
        jwtProperties.setRefreshTokenTtlSeconds(604800L);
        authApplicationService = new AuthApplicationService(userAccountRepository,
                roleDefinitionRepository, permissionDefinitionRepository, rolePermissionBindingRepository,
                refreshTokenRepository, outboxEventRepository, jwtTokenProvider, jwtProperties,
                passwordEncoder, objectMapper, captchaService, idempotencyService, loginAttemptService,
                authCacheService);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void accountSnapshotRoundTripsWithJitteredTtlAndAccountKey() throws Exception {
        AuthCacheService cache = redisCache();
        AccountAuthCacheSnapshot snapshot = new AccountAuthCacheSnapshot(42L, "ACTIVE", "default",
                new LinkedHashSet<>(List.of("DOCTOR", "ADMIN")), 3L, 5L);

        cache.putAccountSnapshot(snapshot);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(keyCaptor.capture(), payloadCaptor.capture(), ttlCaptor.capture());
        assertThat(keyCaptor.getValue()).isEqualTo("cloudclinic:auth:account-version:42");
        assertThat(ttlCaptor.getValue().toSeconds()).isBetween(300L, 330L);
        assertThat(objectMapper.readValue(payloadCaptor.getValue(), AccountAuthCacheSnapshot.class))
                .isEqualTo(snapshot);

        when(valueOperations.get("cloudclinic:auth:account-version:42"))
                .thenReturn(payloadCaptor.getValue());
        assertThat(cache.getAccountSnapshot(42L)).isEqualTo(snapshot);
    }

    @Test
    void evictAccountAndEvictAccountsDeleteInBatchesOfFiveHundred() {
        AuthCacheService cache = redisCache();

        cache.evictAccount(7L);
        verify(redisTemplate).delete("cloudclinic:auth:account-version:7");

        List<Long> accountIds = IntStream.rangeClosed(1, 1201)
                .mapToObj(Long::valueOf)
                .toList();
        cache.evictAccounts(accountIds);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> batchCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(redisTemplate, times(3)).delete(batchCaptor.capture());
        List<Collection<String>> batches = batchCaptor.getAllValues();
        assertThat(batches).extracting(Collection::size).containsExactly(500, 500, 201);
        List<String> firstBatch = new ArrayList<>(batches.get(0));
        List<String> secondBatch = new ArrayList<>(batches.get(1));
        List<String> thirdBatch = new ArrayList<>(batches.get(2));
        assertThat(firstBatch.get(0)).isEqualTo("cloudclinic:auth:account-version:1");
        assertThat(firstBatch.get(499)).isEqualTo("cloudclinic:auth:account-version:500");
        assertThat(secondBatch.get(0)).isEqualTo("cloudclinic:auth:account-version:501");
        assertThat(thirdBatch.get(200)).isEqualTo("cloudclinic:auth:account-version:1201");
    }

    @Test
    void rolePermissionsRoundTripWithJitteredTtlAndAreEvictedByRoleKey() throws Exception {
        AuthCacheService cache = redisCache();
        List<String> permissions = List.of("auth.me", "auth.permissions");

        cache.putRolePermissions("DOCTOR", permissions);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(keyCaptor.capture(), payloadCaptor.capture(), ttlCaptor.capture());
        assertThat(keyCaptor.getValue()).isEqualTo("cloudclinic:auth:role-perms:DOCTOR");
        assertThat(ttlCaptor.getValue().toSeconds()).isBetween(900L, 990L);
        assertThat(objectMapper.readValue(payloadCaptor.getValue(), new TypeReference<List<String>>() {
        }))
                .containsExactlyElementsOf(permissions);

        when(valueOperations.get("cloudclinic:auth:role-perms:DOCTOR"))
                .thenReturn(payloadCaptor.getValue());
        assertThat(cache.getRolePermissions("DOCTOR")).containsExactlyElementsOf(permissions);

        cache.evictRolePermissions("DOCTOR");
        verify(redisTemplate).delete("cloudclinic:auth:role-perms:DOCTOR");
    }

    @Test
    void redisRuntimeFailuresDegradeToCacheMissAndNoopWithoutThrowing() {
        AuthCacheService cache = redisCache();
        AccountAuthCacheSnapshot snapshot = new AccountAuthCacheSnapshot(1L, "ACTIVE", "default",
                Set.of("DOCTOR"), 0L, 0L);
        when(valueOperations.get(anyString())).thenThrow(new RuntimeException("redis down"));
        when(redisTemplate.delete(anyString())).thenThrow(new RuntimeException("redis down"));
        when(redisTemplate.delete(any(Collection.class))).thenThrow(new RuntimeException("redis down"));
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        assertThat(cache.getAccountSnapshot(1L)).isNull();
        assertThat(cache.getRolePermissions("DOCTOR")).isNull();
        cache.putAccountSnapshot(snapshot);
        cache.putRolePermissions("DOCTOR", List.of("auth.me"));
        cache.evictAccount(1L);
        cache.evictAccounts(List.of(1L, 2L));
        cache.evictRolePermissions("DOCTOR");
    }

    @Test
    void disabledCacheNeverTouchesRedis() {
        AuthCacheService cache = new AuthCacheService(providerOf(redisTemplate), objectMapper,
                new RedisCacheProperties());

        assertThat(cache.getAccountSnapshot(1L)).isNull();
        assertThat(cache.getRolePermissions("DOCTOR")).isNull();
        cache.putAccountSnapshot(new AccountAuthCacheSnapshot(1L, "ACTIVE", "default",
                Set.of("DOCTOR"), 0L, 0L));
        cache.putRolePermissions("DOCTOR", List.of("auth.me"));
        cache.evictAccount(1L);
        cache.evictAccounts(List.of(1L));
        cache.evictRolePermissions("DOCTOR");

        verifyNoInteractions(redisTemplate, valueOperations);
    }

    @Test
    void validateTokenVersionUsesCachedSnapshotAndPreservesValidationOrder() {
        AccountAuthCacheSnapshot active = new AccountAuthCacheSnapshot(1L, "ACTIVE", "default",
                Set.of("DOCTOR"), 3L, 5L);

        when(authCacheService.getAccountSnapshot(1L)).thenReturn(active);
        TokenVersionValidationResponse response = authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 5L, 3L));
        assertThat(response.accountId()).isEqualTo(1L);
        assertThat(response.accountStatus()).isEqualTo("ACTIVE");
        assertThat(response.permissionsVersion()).isEqualTo(5L);
        assertThat(response.tokenVersion()).isEqualTo(3L);

        assertThatThrownBy(() -> authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "ADMIN", "default", 5L, 3L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_REQUIRED);
        assertThatThrownBy(() -> authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "other", 5L, 3L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTH_REQUIRED);
        assertThatThrownBy(() -> authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 4L, 2L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REVOKED);
        assertThatThrownBy(() -> authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 4L, 3L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PERMISSION_VERSION_EXPIRED);

        when(authCacheService.getAccountSnapshot(1L)).thenReturn(
                new AccountAuthCacheSnapshot(1L, "LOCKED", "default", Set.of("DOCTOR"), 3L, 5L));
        assertThatThrownBy(() -> authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "ADMIN", "other", 0L, 0L)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);

        verifyNoInteractions(userAccountRepository);
    }

    @Test
    void validateTokenVersionMissLoadsDatabaseAndBackfillsSnapshot() {
        UserAccount account = activeAccount(1L, "DOCTOR");
        account.setTokenVersion(3L);
        account.setPermissionsVersion(5L);
        when(authCacheService.getAccountSnapshot(1L)).thenReturn(null);
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));

        authApplicationService.validateTokenVersion(
                new ValidateTokenVersionRequest(1L, "DOCTOR", "default", 5L, 3L));

        ArgumentCaptor<AccountAuthCacheSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(AccountAuthCacheSnapshot.class);
        verify(authCacheService).putAccountSnapshot(snapshotCaptor.capture());
        assertThat(snapshotCaptor.getValue()).isEqualTo(new AccountAuthCacheSnapshot(
                1L, "ACTIVE", "default", Set.of("DOCTOR"), 3L, 5L));
    }

    @Test
    void resolveEnabledPermissionsPrefersCacheAndBackfillsOnMiss() {
        UserAccount account = activeAccount(1L, "DOCTOR");
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(authCacheService.getRolePermissions("DOCTOR")).thenReturn(List.of("auth.me"));

        PermissionResponse cached = authApplicationService.permissions(1L, "DOCTOR");

        assertThat(cached.getPermissions()).containsExactly("auth.me");
        verifyNoInteractions(rolePermissionBindingRepository, permissionDefinitionRepository);

        when(authCacheService.getRolePermissions("DOCTOR")).thenReturn(null);
        when(rolePermissionBindingRepository.findByRoleCodeIn(Set.of("DOCTOR")))
                .thenReturn(List.of(binding("DOCTOR", "auth.permissions"), binding("DOCTOR", "auth.me")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.permissions", "auth.me")))
                .thenReturn(List.of(enabledPermission("auth.me"), enabledPermission("auth.permissions")));

        PermissionResponse resolved = authApplicationService.permissions(1L, "DOCTOR");

        assertThat(resolved.getPermissions()).containsExactly("auth.me", "auth.permissions");
        verify(authCacheService).putRolePermissions("DOCTOR", List.of("auth.me", "auth.permissions"));
    }

    @Test
    void logoutSwitchRoleAndDisableAccountEvictAccountAfterCommit() {
        UserAccount logoutAccount = activeAccount(1L, "DOCTOR");
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(logoutAccount));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of());
        executeAndTriggerAfterCommit(() -> authApplicationService.logout(1L),
                () -> verify(authCacheService, never()).evictAccount(1L));
        verify(authCacheService).evictAccount(1L);
        clearInvocations(authCacheService);

        AuthApplicationService switchService = authApplicationService;
        UserAccount switchAccount = activeAccount(1L, "DOCTOR");
        switchAccount.setRoles(Set.of("DOCTOR", "ADMIN"));
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(switchAccount));
        when(roleDefinitionRepository.findByRoleCode("ADMIN")).thenReturn(Optional.of(enabledRole("ADMIN")));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong())).thenReturn("access");
        SwitchRoleRequest switchRequest = new SwitchRoleRequest();
        switchRequest.setTargetRole("ADMIN");
        executeAndTriggerAfterCommit(() -> switchService.switchRole(1L, switchRequest),
                () -> verify(authCacheService, never()).evictAccount(1L));
        verify(authCacheService).evictAccount(1L);
        clearInvocations(authCacheService);

        UserAccount disableAccount = activeAccount(1L, "DOCTOR");
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(disableAccount));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of());
        DisableAccountRequest disableRequest = new DisableAccountRequest();
        disableRequest.setReason("disabled");
        executeAndTriggerAfterCommit(() -> switchService.disableAccount(1L, disableRequest),
                () -> verify(authCacheService, never()).evictAccount(1L));
        verify(authCacheService).evictAccount(1L);
    }

    @Test
    void bindAccountRolesEvictsAccountOnlyInMutationBranchAfterCommit() {
        UserAccount account = activeAccount(1L, "DOCTOR");
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(account));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("ADMIN")))
                .thenReturn(List.of(enabledRole("ADMIN")));
        when(refreshTokenRepository.findByAccountIdAndRevokedFalse(1L)).thenReturn(List.of());
        BindAccountRolesRequest changedRequest = new BindAccountRolesRequest();
        changedRequest.setRoles(Set.of("ADMIN"));
        changedRequest.setDefaultRole("ADMIN");
        changedRequest.setTenant("default");

        executeAndTriggerAfterCommit(() -> authApplicationService.bindAccountRoles(1L, changedRequest, "change"),
                () -> verify(authCacheService, never()).evictAccount(1L));
        verify(authCacheService).evictAccount(1L);

        UserAccount unchangedAccount = activeAccount(1L, "DOCTOR");
        when(userAccountRepository.findByAccountId(1L)).thenReturn(Optional.of(unchangedAccount));
        when(roleDefinitionRepository.findByRoleCodeIn(Set.of("DOCTOR")))
                .thenReturn(List.of(enabledRole("DOCTOR")));
        BindAccountRolesRequest unchangedRequest = new BindAccountRolesRequest();
        unchangedRequest.setRoles(Set.of("DOCTOR"));
        unchangedRequest.setDefaultRole("DOCTOR");
        unchangedRequest.setTenant("default");
        authApplicationService.bindAccountRoles(1L, unchangedRequest, "unchanged");
        verify(authCacheService, times(1)).evictAccount(1L);
    }

    @Test
    void replaceRolePermissionsEvictsRoleAndAffectedAccountsAfterCommit() {
        UserAccount account = activeAccount(1L, "DOCTOR");
        ReplaceRolePermissionsRequest request = new ReplaceRolePermissionsRequest();
        request.setPermissionCodes(Set.of("auth.permissions"));
        request.setReason("replace");
        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));
        when(permissionDefinitionRepository.findByPermissionCodeIn(Set.of("auth.permissions")))
                .thenReturn(List.of(enabledPermission("auth.permissions")));
        when(rolePermissionBindingRepository.findByRoleCode("DOCTOR"))
                .thenReturn(List.of(binding("DOCTOR", "auth.me")));
        when(userAccountRepository.findByRoleCode("DOCTOR")).thenReturn(List.of(account));

        executeAndTriggerAfterCommit(
                () -> authApplicationService.replaceRolePermissions("DOCTOR", request),
                () -> verify(authCacheService, never()).evictRolePermissions("DOCTOR"));

        verify(authCacheService).evictRolePermissions("DOCTOR");
        verify(authCacheService).evictAccounts(List.of(1L));
    }

    @Test
    void loginAttemptLockEvictsAccountAfterCommitInRequiresNewFlow() {
        LoginAttemptService loginAttemptService = new LoginAttemptService(userAccountRepository, authCacheService);
        UserAccount account = activeAccount(1001L, "DOCTOR");
        account.setFailedLoginAttempts(4);
        when(userAccountRepository.findByAccountId(1001L)).thenReturn(Optional.of(account));

        executeAndTriggerAfterCommit(() -> loginAttemptService.registerFailure(1001L),
                () -> verify(authCacheService, never()).evictAccount(1001L));

        assertThat(account.getAccountStatus()).isEqualTo(AccountStatus.LOCKED);
        assertThat(account.getTokenVersion()).isEqualTo(1L);
        verify(authCacheService).evictAccount(1001L);
    }

    @Test
    void demoAccountGuardEvictsSeededAccountsAfterCommit() {
        DemoAccountGuard guard = new DemoAccountGuard(userAccountRepository, false, authCacheService);
        UserAccount demoAccount = activeAccount(10L, "DOCTOR");
        demoAccount.setUsername("doctor_demo");
        UserAccount adminAccount = activeAccount(20L, "ADMIN");
        adminAccount.setUsername("admin");
        when(userAccountRepository.findByUsernameEndingWithAndAccountStatus("_demo", AccountStatus.ACTIVE))
                .thenReturn(List.of(demoAccount));
        when(userAccountRepository.findByUsername("admin")).thenReturn(Optional.of(adminAccount));

        executeAndTriggerAfterCommit(() -> guard.run(null),
                () -> verify(authCacheService, never()).evictAccounts(any()));

        assertThat(demoAccount.getAccountStatus()).isEqualTo(AccountStatus.LOCKED);
        assertThat(adminAccount.getAccountStatus()).isEqualTo(AccountStatus.LOCKED);
        verify(authCacheService).evictAccounts(List.of(10L, 20L));
    }

    private AuthCacheService redisCache() {
        RedisCacheProperties properties = new RedisCacheProperties();
        properties.setEnabled(true);
        return new AuthCacheService(providerOf(redisTemplate), objectMapper, properties);
    }

    private void executeAndTriggerAfterCommit(Runnable action, Runnable beforeCommitAssertion) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            action.run();
            beforeCommitAssertion.run();
            List<TransactionSynchronization> synchronizations =
                    new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
            assertThat(synchronizations).isNotEmpty();
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private UserAccount activeAccount(Long accountId, String defaultRole) {
        UserAccount account = new UserAccount();
        account.setAccountId(accountId);
        account.setUsername("doctor_demo");
        account.setPasswordHash("hash");
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setDefaultRole(defaultRole);
        account.setRoles(Set.of(defaultRole));
        account.setTenant("default");
        account.setTokenVersion(0L);
        account.setPermissionsVersion(0L);
        account.setFailedLoginAttempts(0);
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

    private PermissionDefinition enabledPermission(String permissionCode) {
        PermissionDefinition permission = new PermissionDefinition();
        permission.setPermissionCode(permissionCode);
        permission.setPermissionName(permissionCode);
        permission.setPermissionType(PermissionType.OPERATION);
        permission.setEnabled(true);
        return permission;
    }

    private RolePermissionBinding binding(String roleCode, String permissionCode) {
        RolePermissionBinding binding = new RolePermissionBinding();
        binding.setRoleCode(roleCode);
        binding.setPermissionCode(permissionCode);
        return binding;
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }
}

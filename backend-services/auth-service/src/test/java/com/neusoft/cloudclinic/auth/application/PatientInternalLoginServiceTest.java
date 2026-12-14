package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.RefreshToken;
import com.neusoft.cloudclinic.auth.domain.RoleDefinition;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.dto.InternalPatientAccountCreateRequest;
import com.neusoft.cloudclinic.auth.dto.InternalPatientAccountCreateResponse;
import com.neusoft.cloudclinic.auth.dto.InternalPatientLoginRequest;
import com.neusoft.cloudclinic.auth.dto.InternalPatientLoginResponse;
import com.neusoft.cloudclinic.auth.repository.RefreshTokenRepository;
import com.neusoft.cloudclinic.auth.repository.RoleDefinitionRepository;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientInternalLoginServiceTest {

    @Mock
    private UserAccountRepository userAccountRepository;
    @Mock
    private RoleDefinitionRepository roleDefinitionRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private CaptchaService captchaService;
    @Mock
    private LoginAttemptService loginAttemptService;

    private PatientInternalLoginService service;

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties();
        jwtProperties.setAccessTokenTtlSeconds(1800L);
        jwtProperties.setRefreshTokenTtlSeconds(604800L);
        service = new PatientInternalLoginService(userAccountRepository, roleDefinitionRepository,
                refreshTokenRepository, passwordEncoder, jwtTokenProvider, jwtProperties, captchaService,
                loginAttemptService);
    }

    @Test
    void loginSuccessReturnsTokensAndPatientRole() {
        mockSuccessfulDependencies(activePatientAccount());

        InternalPatientLoginResponse response = service.login(request());

        assertThat(response.getActiveRole()).isEqualTo("PATIENT");
        assertThat(response.getAccessToken()).isEqualTo("access-token");
        assertThat(response.getRefreshToken()).isNotBlank();
        assertThat(response.getTokenType()).isEqualTo("Bearer");
    }

    @Test
    void loginPasswordMismatchThrowsInvalidCredentials() {
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(activePatientAccount()));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(false);

        assertBusinessError(() -> service.login(request()), ErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void loginDisabledAccountThrowsStateConflict() {
        UserAccount account = activePatientAccount();
        account.setAccountStatus(AccountStatus.DISABLED);
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(true);

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginNonPatientRoleThrowsForbidden() {
        UserAccount account = activePatientAccount();
        account.setRoles(Set.of("DOCTOR"));
        account.setDefaultRole("DOCTOR");
        account.setPatientId(null);
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("DOCTOR")).thenReturn(Optional.of(enabledRole("DOCTOR")));

        assertBusinessError(() -> service.login(request()), ErrorCode.FORBIDDEN);
    }

    @Test
    void loginPatientIdMismatchThrowsStateConflict() {
        UserAccount account = activePatientAccount();
        account.setPatientId(200L);
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginRoleNotEnabledThrowsStateConflict() {
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(activePatientAccount()));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(disabledRole("PATIENT")));

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginReturnsRefreshToken() {
        mockSuccessfulDependencies(activePatientAccount());

        assertThat(service.login(request()).getRefreshToken()).isNotBlank();
    }

    @Test
    void loginReturnsPatientRoleInResponse() {
        mockSuccessfulDependencies(activePatientAccount());

        InternalPatientLoginResponse response = service.login(request());

        assertThat(response.getActiveRole()).isEqualTo("PATIENT");
        assertThat(response.getRoles()).contains("PATIENT");
    }

    @Test
    void createPatientAccountHashesPasswordAndReturnsBoundIdentity() {
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));
        when(userAccountRepository.existsByUsername("13900000001")).thenReturn(false);
        when(userAccountRepository.existsByPatientId(100L)).thenReturn(false);
        when(userAccountRepository.existsByAccountId(anyLong())).thenReturn(false);
        when(passwordEncoder.encode("password")).thenReturn("encoded-password");
        when(userAccountRepository.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        InternalPatientAccountCreateResponse response = service.createPatientAccount(createRequest());

        assertThat(response.authUsername()).isEqualTo("13900000001");
        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.activeRole()).isEqualTo("PATIENT");
    }

    @Test
    void createPatientAccountRejectsDuplicateUsername() {
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));
        when(userAccountRepository.existsByUsername("13900000001")).thenReturn(true);

        assertBusinessError(() -> service.createPatientAccount(createRequest()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void createPatientAccountRejectsDuplicatePatientId() {
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));
        when(userAccountRepository.existsByUsername("13900000001")).thenReturn(false);
        when(userAccountRepository.existsByPatientId(100L)).thenReturn(true);

        assertBusinessError(() -> service.createPatientAccount(createRequest()), ErrorCode.STATE_CONFLICT);
    }

    private void mockSuccessfulDependencies(UserAccount account) {
        when(userAccountRepository.findByUsername("patient_user")).thenReturn(Optional.of(account));
        when(passwordEncoder.matches("pass", "hash")).thenReturn(true);
        when(roleDefinitionRepository.findByRoleCode("PATIENT")).thenReturn(Optional.of(enabledRole("PATIENT")));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(any(), any(), any(), any(), any(), any(), any(), any(),
                anyLong(), anyLong())).thenReturn("access-token");
    }

    private InternalPatientLoginRequest request() {
        InternalPatientLoginRequest request = new InternalPatientLoginRequest();
        request.setAuthUsername("patient_user");
        request.setPassword("pass");
        request.setPatientId(100L);
        request.setCaptchaId("captcha-id");
        request.setCaptcha("ABCD");
        return request;
    }

    private InternalPatientAccountCreateRequest createRequest() {
        InternalPatientAccountCreateRequest request = new InternalPatientAccountCreateRequest();
        request.setAuthUsername("13900000001");
        request.setPassword("password");
        request.setPatientId(100L);
        request.setTenant("default");
        return request;
    }

    private UserAccount activePatientAccount() {
        UserAccount account = new UserAccount();
        account.setAccountId(1L);
        account.setUsername("patient_user");
        account.setPasswordHash("hash");
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setDefaultRole("PATIENT");
        account.setRoles(Set.of("PATIENT"));
        account.setPatientId(100L);
        account.setTenant("default");
        account.setTokenVersion(0L);
        account.setPermissionsVersion(0L);
        return account;
    }

    private RoleDefinition enabledRole(String roleCode) {
        RoleDefinition role = new RoleDefinition();
        role.setRoleCode(roleCode);
        role.setEnabled(true);
        return role;
    }

    private RoleDefinition disabledRole(String roleCode) {
        RoleDefinition role = enabledRole(roleCode);
        role.setEnabled(false);
        return role;
    }

    private void assertBusinessError(ThrowingCall call, ErrorCode errorCode) {
        assertThatThrownBy(call::invoke)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void invoke();
    }
}

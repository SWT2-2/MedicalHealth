package com.neusoft.cloudclinic.patient.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.patient.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.patient.domain.PatientProfile;
import com.neusoft.cloudclinic.patient.domain.PatientStatus;
import com.neusoft.cloudclinic.patient.domain.ProfileStatus;
import com.neusoft.cloudclinic.patient.dto.PatientLoginRequest;
import com.neusoft.cloudclinic.patient.dto.PatientLoginResponse;
import com.neusoft.cloudclinic.patient.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.patient.repository.PatientProfileRepository;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientLoginApplicationServiceTest {

    @Mock
    private PatientProfileRepository patientProfileRepository;
    @Mock
    private AuthServiceClient authServiceClient;

    private PatientLoginApplicationService service;

    @BeforeEach
    void setUp() {
        service = new PatientLoginApplicationService(patientProfileRepository, authServiceClient);
    }

    @Test
    void loginSucceedsForBoundPatient() {
        mockBoundPatient();
        when(authServiceClient.loginPatient(any(), any())).thenReturn(authResponse("access", "refresh", 0, 0));

        PatientLoginResponse response = service.login(request());

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.patientId()).isEqualTo(100L);
        assertThat(response.activeRole()).isEqualTo("PATIENT");
    }

    @Test
    void loginUsesAuthUsernameNotPhone() {
        mockBoundPatient();
        when(authServiceClient.loginPatient(any(), any())).thenReturn(authResponse("access", "refresh", 0, 0));

        service.login(request());

        verify(authServiceClient).loginPatient(argThat(req -> req.authUsername().equals("patient_user")), any());
    }

    @Test
    void loginRejectsNonexistentPhone() {
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.empty());

        assertBusinessError(() -> service.login(request()), ErrorCode.INVALID_CREDENTIALS);
    }

    @Test
    void loginRejectsDisabledPatient() {
        PatientProfile profile = boundPatient();
        profile.setStatus(PatientStatus.DISABLED);
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.of(profile));

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginRejectsUnboundPatient() {
        PatientProfile profile = boundPatient();
        profile.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.of(profile));

        assertThatThrownBy(() -> service.login(request()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未绑定账号")
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginRejectsNullAuthAccountId() {
        PatientProfile profile = boundPatient();
        profile.setAuthAccountId(null);
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.of(profile));

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginRejectsBlankAuthUsername() {
        PatientProfile profile = boundPatient();
        profile.setAuthUsername("");
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.of(profile));

        assertBusinessError(() -> service.login(request()), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginReturnsTokensExactlyFromAuthClient() {
        mockBoundPatient();
        when(authServiceClient.loginPatient(any(), any()))
                .thenReturn(authResponse("access-token-x", "refresh-token-y", 1, 2));

        PatientLoginResponse response = service.login(request());

        assertThat(response.accessToken()).isEqualTo("access-token-x");
        assertThat(response.refreshToken()).isEqualTo("refresh-token-y");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600);
        assertThat(response.activeRole()).isEqualTo("PATIENT");
        assertThat(response.permissionsVersion()).isEqualTo(1);
        assertThat(response.tokenVersion()).isEqualTo(2);
    }

    @Test
    void loginPassesPatientIdToAuthClient() {
        mockBoundPatient();
        when(authServiceClient.loginPatient(any(), any())).thenReturn(authResponse("access", "refresh", 0, 0));

        service.login(request());

        verify(authServiceClient).loginPatient(argThat(req -> req.patientId().equals(100L)), any());
    }

    @Test
    void loginLetsAuthPatientLoginVerifyCaptchaOnce() {
        mockBoundPatient();
        when(authServiceClient.loginPatient(any(), any())).thenReturn(authResponse("access", "refresh", 0, 0));

        service.login(new PatientLoginRequest("13800000001", "pass", "captcha-id", "7K4D", null));

        verify(authServiceClient, never()).verifyCaptcha(any(), any());
        verify(authServiceClient).loginPatient(
                argThat(req -> "captcha-id".equals(req.captchaId()) && "7K4D".equals(req.captcha())),
                any());
    }

    private void mockBoundPatient() {
        when(patientProfileRepository.findByPhone("13800000001")).thenReturn(Optional.of(boundPatient()));
    }

    private PatientProfile boundPatient() {
        PatientProfile profile = new PatientProfile();
        setId(profile, 100L);
        profile.setPatientNo("P202606170001");
        profile.setRealName("张三");
        profile.setPhone("13800000001");
        profile.setStatus(PatientStatus.ACTIVE);
        profile.setProfileStatus(ProfileStatus.INCOMPLETE);
        profile.setAccountBindingStatus(AccountBindingStatus.BOUND);
        profile.setAuthAccountId(1L);
        profile.setAuthUsername("patient_user");
        return profile;
    }

    private PatientLoginRequest request() {
        return new PatientLoginRequest("13800000001", "pass");
    }

    private AuthServiceClient.AuthLoginResponse authResponse(String access, String refresh, long permissionsVersion,
            long tokenVersion) {
        return new AuthServiceClient.AuthLoginResponse(access, refresh, "Bearer", 3600, "PATIENT",
                Set.of("PATIENT"), permissionsVersion, tokenVersion);
    }

    private void assertBusinessError(ThrowingCall call, ErrorCode errorCode) {
        assertThatThrownBy(call::invoke)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private void setId(Object entity, Long id) {
        try {
            Field field = entity.getClass().getSuperclass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void invoke();
    }
}

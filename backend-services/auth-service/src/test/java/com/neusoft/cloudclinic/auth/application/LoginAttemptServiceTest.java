package com.neusoft.cloudclinic.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoginAttemptServiceTest {

    @Mock
    private UserAccountRepository userAccountRepository;

    private LoginAttemptService loginAttemptService;

    @BeforeEach
    void setUp() {
        loginAttemptService = new LoginAttemptService(userAccountRepository);
    }

    @Test
    void locksAccountAfterMaximumConsecutiveFailures() {
        UserAccount account = activeAccount();
        when(userAccountRepository.findByAccountId(1001L)).thenReturn(Optional.of(account));

        for (int attempt = 1; attempt < LoginAttemptService.MAX_FAILED_ATTEMPTS; attempt++) {
            loginAttemptService.registerFailure(1001L);
            assertThat(account.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
        }
        loginAttemptService.registerFailure(1001L);

        assertThat(account.getAccountStatus()).isEqualTo(AccountStatus.LOCKED);
        assertThat(account.getFailedLoginAttempts()).isEqualTo(LoginAttemptService.MAX_FAILED_ATTEMPTS);
        assertThat(account.getTokenVersion()).isEqualTo(1L);
    }

    @Test
    void resetClearsConsecutiveFailures() {
        UserAccount account = activeAccount();
        when(userAccountRepository.findByAccountId(1001L)).thenReturn(Optional.of(account));
        loginAttemptService.registerFailure(1001L);
        loginAttemptService.registerFailure(1001L);

        loginAttemptService.reset(1001L);

        assertThat(account.getFailedLoginAttempts()).isZero();
        assertThat(account.getAccountStatus()).isEqualTo(AccountStatus.ACTIVE);
    }

    private UserAccount activeAccount() {
        UserAccount account = new UserAccount();
        account.setAccountId(1001L);
        account.setUsername("doctor_demo");
        account.setAccountStatus(AccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        return account;
    }
}

package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tracks consecutive failed password attempts and locks an account after a threshold.
 *
 * <p>The counter has to be committed even though the login call itself fails with a
 * {@code BusinessException} that rolls the caller transaction back, hence {@code REQUIRES_NEW}.</p>
 */
@Service
public class LoginAttemptService {

    static final int MAX_FAILED_ATTEMPTS = 5;

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final UserAccountRepository userAccountRepository;
    private final AuthCacheService authCacheService;

    public LoginAttemptService(UserAccountRepository userAccountRepository) {
        this(userAccountRepository, AuthCacheService.noop());
    }

    @Autowired
    public LoginAttemptService(UserAccountRepository userAccountRepository, AuthCacheService authCacheService) {
        this.userAccountRepository = userAccountRepository;
        this.authCacheService = authCacheService == null ? AuthCacheService.noop() : authCacheService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registerFailure(Long accountId) {
        UserAccount account = userAccountRepository.findByAccountId(accountId).orElse(null);
        if (account == null || account.getAccountStatus() != AccountStatus.ACTIVE) {
            return;
        }
        int attempts = account.registerFailedLogin();
        boolean locked = attempts >= MAX_FAILED_ATTEMPTS;
        if (locked) {
            account.lock();
            account.increaseTokenVersion();
            log.warn("Locked account [{}] after {} consecutive failed login attempts",
                    account.getUsername(), attempts);
        }
        userAccountRepository.save(account);
        if (locked) {
            AfterCommitExecutor.run(() -> authCacheService.evictAccount(accountId));
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reset(Long accountId) {
        UserAccount account = userAccountRepository.findByAccountId(accountId).orElse(null);
        if (account == null || account.getFailedLoginAttempts() == null || account.getFailedLoginAttempts() == 0) {
            return;
        }
        account.resetFailedLogin();
        userAccountRepository.save(account);
    }
}

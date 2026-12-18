package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.AccountStatus;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Flyway demo migrations seed accounts that share the documented password ({@code admin} and the
 * {@code *_demo} accounts). Those known credentials must not remain usable on a deployment that is
 * not an intentional demo, so when demo accounts are disabled this guard locks every active seeded
 * account and bumps its token version, which also invalidates tokens issued before the lock.
 */
@Component
public class DemoAccountGuard implements ApplicationRunner {

    static final String DEMO_USERNAME_SUFFIX = "_demo";
    static final String SEEDED_ADMIN_USERNAME = "admin";

    private static final Logger log = LoggerFactory.getLogger(DemoAccountGuard.class);

    private final UserAccountRepository userAccountRepository;
    private final boolean demoAccountsEnabled;
    private final AuthCacheService authCacheService;

    public DemoAccountGuard(UserAccountRepository userAccountRepository,
            @Value("${cloudclinic.demo-accounts.enabled:true}") boolean demoAccountsEnabled) {
        this(userAccountRepository, demoAccountsEnabled, AuthCacheService.noop());
    }

    @Autowired
    public DemoAccountGuard(UserAccountRepository userAccountRepository,
            @Value("${cloudclinic.demo-accounts.enabled:true}") boolean demoAccountsEnabled,
            AuthCacheService authCacheService) {
        this.userAccountRepository = userAccountRepository;
        this.demoAccountsEnabled = demoAccountsEnabled;
        this.authCacheService = authCacheService == null ? AuthCacheService.noop() : authCacheService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (demoAccountsEnabled) {
            log.info("Demo accounts are enabled (cloudclinic.demo-accounts.enabled=true). "
                    + "Do not enable them for internet-facing deployments; use the prod profile instead.");
            return;
        }
        List<UserAccount> seededAccounts = new ArrayList<>(
                userAccountRepository.findByUsernameEndingWithAndAccountStatus(DEMO_USERNAME_SUFFIX,
                        AccountStatus.ACTIVE));
        userAccountRepository.findByUsername(SEEDED_ADMIN_USERNAME)
                .filter(account -> account.getAccountStatus() == AccountStatus.ACTIVE)
                .ifPresent(seededAccounts::add);
        if (seededAccounts.isEmpty()) {
            log.info("Demo accounts are disabled and no active seeded account was found.");
            return;
        }
        for (UserAccount account : seededAccounts) {
            account.increaseTokenVersion();
            account.lock();
        }
        userAccountRepository.saveAll(seededAccounts);
        List<Long> lockedAccountIds = seededAccounts.stream()
                .map(UserAccount::getAccountId)
                .toList();
        AfterCommitExecutor.run(() -> authCacheService.evictAccounts(lockedAccountIds));
        log.warn("Demo accounts are disabled (cloudclinic.demo-accounts.enabled=false); locked {} seeded "
                        + "account(s) and revoked their outstanding tokens: {}",
                seededAccounts.size(),
                seededAccounts.stream().map(UserAccount::getUsername).toList());
    }
}

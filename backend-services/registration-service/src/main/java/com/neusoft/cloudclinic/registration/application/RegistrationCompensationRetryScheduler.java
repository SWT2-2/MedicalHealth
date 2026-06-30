package com.neusoft.cloudclinic.registration.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RegistrationCompensationRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(RegistrationCompensationRetryScheduler.class);

    private final RegistrationApplicationService registrationApplicationService;
    private final boolean enabled;

    public RegistrationCompensationRetryScheduler(RegistrationApplicationService registrationApplicationService,
            @Value("${cloudclinic.registration.compensation.retry.enabled:true}") boolean enabled) {
        this.registrationApplicationService = registrationApplicationService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${cloudclinic.registration.compensation.retry.fixed-delay-ms:30000}")
    public void retryDueCompensations() {
        if (!enabled) {
            return;
        }
        try {
            int retried = registrationApplicationService.retryDueCompensations();
            if (retried > 0) {
                log.info("Retried {} registration compensations", retried);
            }
        } catch (RuntimeException ex) {
            log.warn("Registration compensation retry pass failed", ex);
        }
    }
}

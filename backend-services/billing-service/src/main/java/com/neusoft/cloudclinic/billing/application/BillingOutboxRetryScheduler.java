package com.neusoft.cloudclinic.billing.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BillingOutboxRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(BillingOutboxRetryScheduler.class);

    private final BillingOutboxDispatcher outboxDispatcher;
    private final boolean enabled;

    public BillingOutboxRetryScheduler(BillingOutboxDispatcher outboxDispatcher,
            @Value("${cloudclinic.outbox.retry.enabled:true}") boolean enabled) {
        this.outboxDispatcher = outboxDispatcher;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${cloudclinic.outbox.retry.fixed-delay-ms:30000}")
    public void dispatchPendingEvents() {
        if (!enabled) {
            return;
        }
        try {
            int published = outboxDispatcher.dispatchNewEvents();
            int retried = outboxDispatcher.retryDueFailedEvents();
            if (published > 0 || retried > 0) {
                log.info("Dispatched {} new and retried {} billing outbox events", published, retried);
            }
        } catch (RuntimeException ex) {
            log.warn("Billing outbox dispatch pass failed", ex);
        }
    }
}

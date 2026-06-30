package com.neusoft.cloudclinic.prescription.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PrescriptionOutboxRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionOutboxRetryScheduler.class);

    private final PrescriptionOutboxDispatcher outboxDispatcher;
    private final boolean enabled;

    public PrescriptionOutboxRetryScheduler(PrescriptionOutboxDispatcher outboxDispatcher,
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
                log.info("Dispatched {} new and retried {} prescription outbox events", published, retried);
            }
        } catch (RuntimeException ex) {
            log.warn("Prescription outbox dispatch pass failed", ex);
        }
    }
}

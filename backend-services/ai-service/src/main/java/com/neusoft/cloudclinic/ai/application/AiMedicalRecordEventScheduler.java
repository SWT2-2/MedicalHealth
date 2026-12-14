package com.neusoft.cloudclinic.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiMedicalRecordEventScheduler {

    private static final Logger log = LoggerFactory.getLogger(AiMedicalRecordEventScheduler.class);

    private final AiMedicalRecordEventDispatcher dispatcher;
    private final boolean enabled;

    public AiMedicalRecordEventScheduler(AiMedicalRecordEventDispatcher dispatcher,
            @Value("${cloudclinic.outbox.retry.enabled:true}") boolean enabled) {
        this.dispatcher = dispatcher;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${cloudclinic.outbox.retry.fixed-delay-ms:15000}")
    public void dispatchPendingEvents() {
        if (!enabled) {
            return;
        }
        try {
            int published = dispatcher.dispatchNewEvents();
            int retried = dispatcher.retryDueFailedEvents();
            if (published > 0 || retried > 0) {
                log.info("Dispatched {} new and retried {} AI outbox events", published, retried);
            }
        } catch (RuntimeException ex) {
            log.warn("AI outbox dispatch pass failed", ex);
        }
    }
}

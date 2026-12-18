package com.neusoft.cloudclinic.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiPendingActionScheduler {

    private static final Logger log = LoggerFactory.getLogger(AiPendingActionScheduler.class);

    private final AiPendingActionService pendingActionService;
    private final boolean enabled;

    public AiPendingActionScheduler(AiPendingActionService pendingActionService,
            @Value("${cloudclinic.ai.pending-action.cleanup.enabled:true}") boolean enabled) {
        this.pendingActionService = pendingActionService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${cloudclinic.ai.pending-action.cleanup.fixed-delay-ms:60000}")
    public void cleanupExpiredActions() {
        if (!enabled) {
            return;
        }
        try {
            int expired = pendingActionService.expireStaleActions();
            if (expired > 0) {
                log.info("Expired {} stale AI pending actions", expired);
            }
        } catch (RuntimeException ex) {
            log.warn("AI pending action cleanup pass failed", ex);
        }
    }
}

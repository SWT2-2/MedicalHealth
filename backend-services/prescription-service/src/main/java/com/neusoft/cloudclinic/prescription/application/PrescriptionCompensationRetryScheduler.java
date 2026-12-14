package com.neusoft.cloudclinic.prescription.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PrescriptionCompensationRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionCompensationRetryScheduler.class);

    private final PrescriptionApplicationService prescriptionApplicationService;
    private final PrescriptionCompensationRetrier compensationRetrier;
    private final boolean enabled;

    public PrescriptionCompensationRetryScheduler(PrescriptionApplicationService prescriptionApplicationService,
            PrescriptionCompensationRetrier compensationRetrier,
            @Value("${cloudclinic.prescription.compensation.retry.enabled:true}") boolean enabled) {
        this.prescriptionApplicationService = prescriptionApplicationService;
        this.compensationRetrier = compensationRetrier;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${cloudclinic.prescription.compensation.retry.fixed-delay-ms:60000}")
    public void retryDueCompensations() {
        if (!enabled) {
            return;
        }
        try {
            int retried = 0;
            for (Long prescriptionId : prescriptionApplicationService.dueCompensationIds()) {
                try {
                    compensationRetrier.retry(prescriptionId);
                    retried++;
                } catch (RuntimeException ex) {
                    log.warn("Failed to retry prescription compensation prescriptionId={}", prescriptionId, ex);
                }
            }
            if (retried > 0) {
                log.info("Retried {} prescription compensations", retried);
            }
        } catch (RuntimeException ex) {
            log.warn("Prescription compensation retry pass failed", ex);
        }
    }
}

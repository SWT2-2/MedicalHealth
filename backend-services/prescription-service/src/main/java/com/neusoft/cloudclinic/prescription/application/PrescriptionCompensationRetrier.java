package com.neusoft.cloudclinic.prescription.application;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each compensation retry runs in its own transaction so one failing prescription cannot poison a
 * scheduler sweep, and the remote call no longer holds a shared transaction open for the whole batch.
 */
@Component
public class PrescriptionCompensationRetrier {

    private final PrescriptionApplicationService prescriptionApplicationService;

    public PrescriptionCompensationRetrier(PrescriptionApplicationService prescriptionApplicationService) {
        this.prescriptionApplicationService = prescriptionApplicationService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retry(Long prescriptionId) {
        prescriptionApplicationService.retryWithdrawCompensation(prescriptionId);
    }
}

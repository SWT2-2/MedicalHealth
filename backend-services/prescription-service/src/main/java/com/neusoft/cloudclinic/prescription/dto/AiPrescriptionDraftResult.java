package com.neusoft.cloudclinic.prescription.dto;

import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;

/**
 * Minimal AI draft result: the id/no/version triple the agent needs together with the persisted
 * status (always {@code DRAFT}).
 */
public record AiPrescriptionDraftResult(Long prescriptionId, String prescriptionNo, Long version,
        PrescriptionStatus status) {
}
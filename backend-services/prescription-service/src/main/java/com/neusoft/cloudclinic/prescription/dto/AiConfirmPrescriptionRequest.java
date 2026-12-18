package com.neusoft.cloudclinic.prescription.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.constraints.NotNull;

/**
 * Internal AI prescription confirmation request. Reuses the standard confirmation rules
 * (review record ownership, version match, manual override for high risk / degraded reviews).
 */
public record AiConfirmPrescriptionRequest(
        InternalActorEnvelope actor,
        @NotNull Long prescriptionId,
        @NotNull Long aiReviewRecordId,
        String manualOverrideReason) {
}
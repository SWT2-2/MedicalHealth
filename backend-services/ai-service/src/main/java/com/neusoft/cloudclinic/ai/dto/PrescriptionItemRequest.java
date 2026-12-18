package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * One doctor-adjusted prescription line of the T4-2 confirmation phase.
 *
 * <p>Only real catalog medicines are acceptable: {@code drugId} must reference a medicine that the
 * catalog returned during Phase A and {@code drugName} must be non-blank. Prices are never supplied
 * by the client or the model — {@code prescription-service} always overwrites them with the
 * catalog price.</p>
 */
public record PrescriptionItemRequest(
        @Positive Long drugId,
        @NotBlank @Size(max = 200) String drugName,
        @Size(max = 100) String dosage,
        @Size(max = 100) String usageMethod,
        @Size(max = 100) String frequency,
        @Positive @Max(365) Integer durationDays,
        @NotNull @Positive @Max(10000) Integer quantity,
        @Size(max = 500) String remarks
) {
}

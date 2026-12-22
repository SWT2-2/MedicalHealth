package com.neusoft.cloudclinic.prescription.dto;

import jakarta.validation.constraints.Size;

/**
 * One prescribed drug line submitted to the deterministic CDSS preview.
 *
 * <p>Deliberately contains no {@code age}, {@code gender} or {@code allergyHistory}: those facts are
 * resolved server-side from visit-case ownership and the trusted patient-service summary. Any such
 * field uploaded by a client is ignored by Jackson and never reaches the engine.</p>
 */
public record CdssDrugItemRequest(
        Long drugId,
        @Size(max = 200) String drugName,
        @Size(max = 200) String dosage,
        @Size(max = 200) String usageMethod,
        @Size(max = 200) String frequency,
        @Size(max = 200) String remarks,
        Integer durationDays,
        Integer quantity) {
}

package com.neusoft.cloudclinic.medicalrecord.dto;

/**
 * Read-only integrity snapshot of a confirmed medical record.
 *
 * <p>{@code contentDigest} is the MD5 of the canonical core clinical text; it is an integrity
 * fingerprint, not a stored credential or encryption key.</p>
 */
public record MedicalRecordIntegrityResponse(
        Long recordId,
        String digestAlgorithm,
        String contentDigest,
        boolean verified,
        String checkedAt
) {
}

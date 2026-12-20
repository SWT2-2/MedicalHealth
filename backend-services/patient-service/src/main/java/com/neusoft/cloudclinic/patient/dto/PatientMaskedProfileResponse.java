package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.IdDocumentType;

/**
 * Read-only masked profile projection for {@code GET /api/patients/me/masked}.
 *
 * <p>Only masked display values are exposed; the original phone, name and id-card number never
 * leave the patient service. Existing profile response fields keep their original meaning.</p>
 */
public record PatientMaskedProfileResponse(
        Long patientId,
        String patientNo,
        String maskedName,
        String maskedPhone,
        String maskedIdDocumentNo,
        IdDocumentType idDocumentType
) {
}

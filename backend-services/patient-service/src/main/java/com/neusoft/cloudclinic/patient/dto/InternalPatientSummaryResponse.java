package com.neusoft.cloudclinic.patient.dto;

import java.time.LocalDate;

/**
 * Internal patient summary shared inside the trust boundary.
 *
 * <p>The 8-argument canonical record keeps the original six clinical fields and adds the two
 * demographics required by the deterministic CDSS engine ({@code gender} / {@code birthDate}).
 * The legacy 4-argument and 6-argument constructors are preserved verbatim and delegate to the
 * canonical constructor with {@code null} demographics so existing callers and the internal
 * controller contract test stay source/binary compatible.</p>
 */
public record InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone,
        String allergyHistory, String pastMedicalHistory, String gender, LocalDate birthDate) {

    /**
     * Legacy six-argument constructor kept for existing callers; demographics stay unknown.
     */
    public InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone,
            String allergyHistory, String pastMedicalHistory) {
        this(patientId, patientNo, realName, phone, allergyHistory, pastMedicalHistory, null, null);
    }

    /**
     * Legacy four-argument constructor kept for existing callers; demographics stay unknown.
     */
    public InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone) {
        this(patientId, patientNo, realName, phone, null, null, null, null);
    }
}

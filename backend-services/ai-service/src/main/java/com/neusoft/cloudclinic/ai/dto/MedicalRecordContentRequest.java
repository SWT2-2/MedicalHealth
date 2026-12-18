package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.Size;

/**
 * The eight real fields of a medical record, aligned field-by-field with
 * {@code medical-record-service} {@code MedicalRecordContentRequest}.
 *
 * <p>Used for both the Phase A structured draft of the T4-3 assistant and the optional doctor
 * adjustment of the confirmation phase; the assistant may never invent a field that is absent
 * here.</p>
 */
public record MedicalRecordContentRequest(
        @Size(max = 2000) String chiefComplaint,
        String presentIllness,
        String pastHistory,
        String physicalExam,
        String auxiliaryExamSummary,
        String treatmentSummary,
        String diagnosis,
        String treatmentAdvice
) {
}

package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Phase A request of the T4-3 AI medical record assistant.
 *
 * <p>Same ownership rules as the prescription assistant: no {@code patientId} is accepted, the
 * patient and attendee are resolved from the real {@code visitCaseId}, {@code ADMIN} actors must
 * pass {@code targetDoctorStaffId} and {@code DOCTOR} actors are locked to their own staff id.
 * {@code clinicalRuleCode} selects one of the three registered clinical rules and defaults to
 * {@code OUTPATIENT_FIRST_VISIT}.</p>
 */
public record MedicalRecordAssistRequest(
        @NotNull @Positive Long visitCaseId,
        @Positive Long targetDoctorStaffId,
        @Size(max = 64) String clinicalRuleCode,
        @Size(max = 2000) String doctorIntent,
        boolean ruleConfirmed
) {
    public MedicalRecordAssistRequest(Long visitCaseId, Long targetDoctorStaffId, String clinicalRuleCode,
            String doctorIntent) {
        this(visitCaseId, targetDoctorStaffId, clinicalRuleCode, doctorIntent, false);
    }
}

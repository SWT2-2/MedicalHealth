package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Phase A request of the T4-2 AI prescription assistant.
 *
 * <p>There is deliberately no {@code patientId} field: the patient and the attending doctor are
 * always reverse looked up from the real {@code visitCaseId} through
 * {@code AiOutpatientClient.getVisitCase} / {@code getVisitClinicalBundle}, so neither the client
 * nor the model can point the assistant at another patient's visit.</p>
 *
 * <p>{@code targetDoctorStaffId} is only honoured for {@code ADMIN} actors and must match the
 * doctor who actually owns the visit case; a {@code DOCTOR} actor is always locked to the staff id
 * of the current authenticated principal.</p>
 */
public record PrescriptionAssistRequest(
        @NotNull @Positive Long visitCaseId,
        @Positive Long targetDoctorStaffId,
        @Size(max = 2000) String doctorIntent,
        @Positive Long templateId
) {
}

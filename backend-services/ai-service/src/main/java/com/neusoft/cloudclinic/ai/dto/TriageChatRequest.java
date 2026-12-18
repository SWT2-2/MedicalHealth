package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Multi-turn AI triage chat request.
 *
 * <p>{@code targetPatientId} is only honoured for {@code ADMIN} actors that already verified the
 * patient upstream; a {@code PATIENT} actor is always locked to the patient id of the current
 * authenticated principal. {@code selectedScheduleId} is an optional intent: when the patient has
 * already picked a real schedule the agent creates a two-phase {@code CREATE_REGISTRATION}
 * pending action instead of writing immediately.</p>
 */
public record TriageChatRequest(
        Long sessionId,
        @Positive Long targetPatientId,
        @NotBlank @Size(max = 2000) String message,
        @Size(max = 255) String chiefComplaint,
        @Size(max = 4000) String symptomDescription,
        @Size(max = 4000) String medicalHistory,
        @Size(max = 255) String visitPurpose,
        @Positive Long departmentId,
        @Positive Long selectedScheduleId
) {
}
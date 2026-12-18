package com.neusoft.cloudclinic.registration.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.constraints.NotNull;

/**
 * Internal contract used by {@code ai-service} to create a registration through Tool Calling.
 *
 * <p>The trusted actor envelope is always resolved server-side by {@code ai-service} (never from
 * LLM output), and the target patient is derived exclusively from
 * {@link InternalActorEnvelope#targetPatientId()}. No {@code patientId}/{@code doctorStaffId}
 * field is accepted here on purpose.</p>
 */
public record AiCreateRegistrationRequest(
        InternalActorEnvelope actor,
        @NotNull Long scheduleId,
        Long preConsultationSessionId) {
}
package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.constraints.Size;

/**
 * Pure-persistence payload for a pre-consultation AI agent turn. {@code actor} is mandatory
 * (carried in the POST body); the patient-service never calls an AI client while recording it.
 */
public record AiAgentTurnRequest(InternalActorEnvelope actor, Long sessionId,
        @Size(max = 255) String chiefComplaint, String symptomDescription, String medicalHistory,
        @Size(max = 255) String visitPurpose, String userMessage, String assistantMessage,
        String conversationSummary, String triageSummary, String promptVersion, String aiRecordId,
        String ragHitSummary) {
}

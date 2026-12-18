package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Confirmation of a previously issued AI triage pending action.
 *
 * <p>The confirmation token is a one-time secret bound to the actor and the server-side signed
 * payload snapshot; the client cannot influence the schedule or the patient in this request.</p>
 */
public record TriageConfirmRequest(
        @NotBlank @Size(max = 64) String pendingActionId,
        @NotBlank @Size(max = 128) String confirmationToken
) {
}
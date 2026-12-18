package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Phase B request of the T4-2 AI prescription assistant.
 *
 * <p>The one-time {@code confirmationToken} is bound to the authenticated doctor and to the signed
 * server-side payload snapshot; the client cannot choose the patient, the doctor or the visit case
 * here. {@code items} is the optional doctor adjustment: when it is present the server always
 * re-runs the deterministic DDI/allergy rules and never reuses a stale {@code riskLevel}.
 * {@code manualOverrideReason} is required (and must be at least 4 characters) whenever the
 * recalculated risk is high or the model round degraded.</p>
 */
public record PrescriptionConfirmRequest(
        @NotBlank @Size(max = 64) String pendingActionId,
        @NotBlank @Size(max = 128) String confirmationToken,
        @Size(max = 500) String manualOverrideReason,
        @Valid List<PrescriptionItemRequest> items
) {
}

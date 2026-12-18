package com.neusoft.cloudclinic.prescription.dto;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Internal AI review write request.
 *
 * <p>{@code prescription-service} persists the review itself and never calls {@code ai-service}
 * back: {@code aiRecordId} is the ai-service interaction record that produced the review,
 * {@code prescriptionVersion} pins the exact draft version under review, and {@code rawResult} is
 * the structured review payload to keep for audit.</p>
 *
 * <p>Risk levels are combined with an explicit lattice
 * {@code UNKNOWN/CRITICAL/HIGH(3) > MEDIUM(2) > LOW(1)}: the higher of the deterministic DDI risk
 * and the AI-normalized risk wins, and {@code degraded=true} always forces {@code HIGH}.</p>
 */
public record AiSavePrescriptionReviewRequest(
        InternalActorEnvelope actor,
        @NotNull Long prescriptionId,
        @NotNull Long prescriptionVersion,
        @NotBlank String aiRecordId,
        String riskLevel,
        String deterministicDdiRisk,
        boolean degraded,
        String medicationSuggestions,
        String interactionWarnings,
        @NotBlank String rawResult) {
}
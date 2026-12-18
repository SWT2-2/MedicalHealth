package com.neusoft.cloudclinic.ai.client;

import java.util.List;

/**
 * Read-only request of the LangGraph prescription sidecar
 * ({@code POST /v1/langchain/prescription-graph}).
 *
 * <p>The sidecar is stateless: it never receives a {@code patientId} and it never persists a draft.
 * Every clinical fact is projected from the server-side {@code VisitClinicalContext} plus the AI
 * draft lines, so nothing the model produced can smuggle a patient identifier into the Python
 * service.</p>
 *
 * <p>{@link DraftItem} is an exact projection of {@code PrescriptionAgentService.DraftLine}: the
 * ai-service has no generic name or medicine code enrichment for a draft line at this point, so
 * those two fields stay {@code null} until the catalog supplies them.</p>
 */
public record LangChainPrescriptionRequest(
        String diagnosisSummary,
        String doctorIntent,
        String allergyHistory,
        String pastMedicalHistory,
        List<DraftItem> items
) {

    public LangChainPrescriptionRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** One draft line; the ranges mirror the Python {@code PrescriptionDraftItemInput} contract. */
    public record DraftItem(
            String drugName,
            String genericName,
            String medicineCode,
            String dosage,
            String frequency,
            Integer durationDays,
            Integer quantity
    ) {
    }
}

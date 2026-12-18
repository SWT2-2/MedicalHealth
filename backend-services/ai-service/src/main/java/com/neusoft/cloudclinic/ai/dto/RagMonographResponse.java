package com.neusoft.cloudclinic.ai.dto;

import java.util.List;

/**
 * Read-only Pharmacopoeia monograph response for one catalog herbal piece.
 *
 * <p>When the sidecar is disabled or unavailable the endpoint still answers 200 but sets
 * {@code available=false} with an explicit message and an empty {@code items} list, instead of
 * failing the clinician's drawer with a 500.</p>
 */
public record RagMonographResponse(
        Long medicineId,
        String medicineCode,
        String genericName,
        String tradeName,
        String herbName,
        String variant,
        String specification,
        String dosageForm,
        String unit,
        String role,
        List<String> requestedSections,
        boolean available,
        String message,
        String retrievalMode,
        Integer elapsedMs,
        List<Section> items
) {

    public record Section(
            String citationId,
            String source,
            String herbName,
            String variant,
            String part,
            String section,
            Integer page,
            String snippet
    ) {
    }
}

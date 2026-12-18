package com.neusoft.cloudclinic.ai.dto;

/**
 * Read-only status of the optional TCM Pharmacopoeia RAG sidecar.
 *
 * <p>{@code enabled} is the configured switch, {@code status} is one of {@code DISABLED}, {@code UP}
 * or {@code DOWN}. {@code retrievalMode} and the corpus counters are copied verbatim from the
 * sidecar's {@code /health} payload and stay {@code null} whenever the sidecar is disabled or
 * unreachable, so the caller can distinguish "off" from "broken" without guessing.</p>
 */
public record RagSidecarStatusResponse(
        boolean enabled,
        String status,
        String baseUrl,
        String retrievalMode,
        String corpusVersion,
        Integer herbCount,
        Integer sectionCount,
        Boolean bgeLoaded,
        String message
) {
}

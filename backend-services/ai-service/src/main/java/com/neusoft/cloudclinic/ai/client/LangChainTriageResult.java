package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * Read-only projection of the LangGraph sidecar triage response
 * ({@code POST /v1/langchain/triage-graph}).
 *
 * <p>The sidecar never writes anything: it only contributes the orchestration trace, the red-flag
 * risk markers and a summary. The ai-service therefore treats a missing or broken sidecar as a
 * non-event and keeps its own Spring AI answer as the single source of truth.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LangChainTriageResult(
        String engine,
        String mode,
        List<String> recommendedDepartments,
        List<String> riskFlags,
        List<String> followUpQuestions,
        String summary,
        List<NodeTrace> graphTrace
) {

    public LangChainTriageResult {
        recommendedDepartments = recommendedDepartments == null ? List.of() : List.copyOf(recommendedDepartments);
        riskFlags = riskFlags == null ? List.of() : List.copyOf(riskFlags);
        followUpQuestions = followUpQuestions == null ? List.of() : List.copyOf(followUpQuestions);
        graphTrace = graphTrace == null ? List.of() : List.copyOf(graphTrace);
    }

    /** One executed LangGraph node ({@code collect_intent -> symptom_analyze -> ...}). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NodeTrace(String node, String status, String detail, Integer elapsedMs) {
    }
}
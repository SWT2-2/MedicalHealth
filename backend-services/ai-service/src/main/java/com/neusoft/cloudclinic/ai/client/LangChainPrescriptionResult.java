package com.neusoft.cloudclinic.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * Read-only projection of the LangGraph sidecar prescription response
 * ({@code POST /v1/langchain/prescription-graph}).
 *
 * <p>The four node graph ({@code collect_context -> ddi_allergy_screen -> dosage_llm_review ->
 * risk_gate}) contributes the orchestration trace, the deterministic Python DDI / allergy double
 * check, the patient counselling points and a risk level that the ai-service may only ever
 * <strong>raise</strong> (fail-closed): a sidecar {@code LOW} must never lower a Java
 * {@code CRITICAL} / {@code UNKNOWN} / {@code HIGH}.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LangChainPrescriptionResult(
        String engine,
        String mode,
        String riskLevel,
        List<String> riskFlags,
        List<String> ddiAlerts,
        List<String> allergyAlerts,
        List<String> counselingPoints,
        String summary,
        List<LangChainTriageResult.NodeTrace> graphTrace
) {

    public LangChainPrescriptionResult {
        riskFlags = riskFlags == null ? List.of() : List.copyOf(riskFlags);
        ddiAlerts = ddiAlerts == null ? List.of() : List.copyOf(ddiAlerts);
        allergyAlerts = allergyAlerts == null ? List.of() : List.copyOf(allergyAlerts);
        counselingPoints = counselingPoints == null ? List.of() : List.copyOf(counselingPoints);
        graphTrace = graphTrace == null ? List.of() : List.copyOf(graphTrace);
    }
}

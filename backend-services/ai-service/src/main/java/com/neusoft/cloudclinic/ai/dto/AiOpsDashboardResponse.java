package com.neusoft.cloudclinic.ai.dto;

import java.util.List;

/**
 * Aggregated payload of the AI operations cockpit ({@code GET /api/ai/ops/dashboard}).
 *
 * <p>The field names are the public contract consumed by the admin ECharts cockpit, so every record
 * component keeps the exact name and the exact shape documented in the phase 4A task book. All
 * percentages are already rounded to one decimal on the service side; when the underlying counter
 * is empty the value is {@code 0.0} instead of a division error.</p>
 *
 * <p>{@code generatedAt} is an ISO-8601 instant string so the browser can render the snapshot time
 * without guessing a time zone.</p>
 */
public record AiOpsDashboardResponse(
        String generatedAt,
        ModeAndStatusSummary modeAndStatusSummary,
        List<ScenarioStat> scenarioDistribution,
        DrugSafetyRiskDistribution drugSafetyRiskDistribution,
        GovernanceStatus governanceStatus,
        DepartmentSummary departmentSummary
) {

    /** Call-mode / terminal-status counters plus the derived rates in percent. */
    public record ModeAndStatusSummary(
            long totalCalls,
            long springAiCalls,
            long degradedCalls,
            long failedCalls,
            long ragHitCount,
            double ragHitRate,
            double degradedRate,
            double successRate
    ) {
    }

    /** One bar of the scenario chart; {@code label} is the Chinese display name. */
    public record ScenarioStat(
            String scenario,
            String label,
            long count,
            long degradedCount
    ) {
    }

    /** Enabled drug-safety rules by level plus the prescription review interceptions by risk. */
    public record DrugSafetyRiskDistribution(
            long highRuleCount,
            long mediumRuleCount,
            long lowRuleCount,
            long totalRuleCount,
            long prescriptionReviewHighCount,
            long prescriptionReviewMediumCount,
            long prescriptionReviewLowCount
    ) {
    }

    /** Real-time Resilience4j circuit breaker state of the AI clients. */
    public record CircuitBreakerStat(
            String name,
            String state,
            double failureRate,
            int bufferedCalls,
            int failedCalls
    ) {
    }

    /** Real-time Resilience4j rate limiter permissions of the AI clients. */
    public record RateLimiterStat(
            String name,
            int availablePermissions,
            int waitingThreads
    ) {
    }

    /** Live governance switches: MCP server, its published tool count and the LangGraph sidecar. */
    public record GovernanceStatus(
            List<CircuitBreakerStat> circuitBreakers,
            List<RateLimiterStat> rateLimiters,
            boolean mcpServerEnabled,
            int mcpToolCount,
            boolean langchainSidecarEnabled,
            boolean ragSidecarEnabled,
            RagSidecarStatusResponse ragSidecarStatus
    ) {
    }

    /** Minimal catalog department reference rendered by the department chart. */
    public record DepartmentItem(
            Long id,
            String code,
            String name
    ) {
    }

    /** Catalog availability flag so the cockpit can show an empty state instead of failing. */
    public record DepartmentSummary(
            boolean catalogAvailable,
            int totalDepartments,
            List<DepartmentItem> departments
    ) {
    }
}

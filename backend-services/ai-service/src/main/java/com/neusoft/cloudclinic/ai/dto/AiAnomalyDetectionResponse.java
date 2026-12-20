package com.neusoft.cloudclinic.ai.dto;

import java.util.List;

/**
 * Read-only anomaly snapshot for {@code GET /api/ai/ops/anomaly-detection}.
 *
 * <p>Risk levels are {@code LOW}, {@code MEDIUM} and {@code HIGH}. An empty interaction table is
 * a valid clean state and yields {@code LOW} with zero anomalies.</p>
 */
public record AiAnomalyDetectionResponse(
        String generatedAt,
        String overallRiskLevel,
        int anomalyCount,
        List<Anomaly> anomalies
) {

    /**
     * One detected anomaly. {@code metric}, {@code observedValue} and {@code threshold} keep the
     * evidence machine-readable instead of hiding it inside the human message.
     */
    public record Anomaly(
            String code,
            String severity,
            String message,
            String metric,
            String observedValue,
            String threshold
    ) {
    }
}

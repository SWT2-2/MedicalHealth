package com.neusoft.cloudclinic.ai.tool;

/**
 * Immutable audit record for a single Spring AI tool invocation.
 */
public record ToolCallTrace(
        String toolName,
        String argumentsSummary,
        String resultSummary,
        boolean success,
        long durationMs
) {
}

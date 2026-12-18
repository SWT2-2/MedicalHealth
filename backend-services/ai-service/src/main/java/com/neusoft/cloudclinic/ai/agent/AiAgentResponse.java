package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.RagChunkHitResponse;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Unified response envelope for every Phase 3 AI agent endpoint.
 *
 * <p>The payload deliberately separates the narrative answer ({@link #reply}) from the
 * machine-usable payload ({@link #structuredData}), the two-phase write intent
 * ({@link #pendingAction}), the audited tool traces ({@link #toolCalls}) and the RAG grounding
 * ({@link #ragHits}) so the front end never has to parse free text.</p>
 */
public record AiAgentResponse(
        Long recordId,
        AiScenario scenario,
        String stage,
        String reply,
        Map<String, Object> structuredData,
        PendingActionView pendingAction,
        List<ToolCallTrace> toolCalls,
        List<RagChunkHitResponse> ragHits,
        AiCallMode mode
) {

    public AiAgentResponse {
        structuredData = structuredData == null ? Map.of() : structuredData;
        toolCalls = toolCalls == null ? List.of() : toolCalls;
        ragHits = ragHits == null ? List.of() : ragHits;
    }

    /**
     * Client-visible projection of a server-side {@code ai_pending_action}. The confirmation token
     * is a one-time secret: it is returned only to the actor that owns the pending action and only
     * its salted hash is persisted server side.
     */
    public record PendingActionView(
            String pendingActionId,
            String confirmationToken,
            AiPendingActionType actionType,
            LocalDateTime expiresAt,
            String payloadSummary
    ) {
    }
}
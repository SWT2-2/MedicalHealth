package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.agent.AiAgentResponse;
import com.neusoft.cloudclinic.ai.agent.TriageAgentService;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.dto.TriageConfirmRequest;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * T4-1 AI triage agent HTTP entry point.
 *
 * <p>The confirmation endpoint requires an explicit {@code Idempotency-Key} header in addition to
 * the one-time {@code confirmationToken}; the chat endpoint intentionally has no idempotency
 * requirement because every turn is a new audited interaction.</p>
 */
@RestController
@RequestMapping("/api/ai/agent")
public class AiAgentController {

    private final TriageAgentService triageAgentService;

    public AiAgentController(TriageAgentService triageAgentService) {
        this.triageAgentService = triageAgentService;
    }

    @PostMapping("/triage/chat")
    public Result<AiAgentResponse> triageChat(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody TriageChatRequest request) {
        return Result.success(triageAgentService.chat(currentUser, request, traceId));
    }

    @PostMapping("/triage/confirm")
    public Result<AiAgentResponse> triageConfirm(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody TriageConfirmRequest request) {
        return Result.success(triageAgentService.confirm(currentUser, request, idempotencyKey, traceId));
    }
}
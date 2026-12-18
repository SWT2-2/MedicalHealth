package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.ai.security.ServiceTokenGuard;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/ai")
public class InternalAiController {

    private final AiApplicationService aiApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalAiController(AiApplicationService aiApplicationService, ServiceTokenGuard serviceTokenGuard) {
        this.aiApplicationService = aiApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping("/scenes/invoke")
    public Result<AiSceneResponse> invoke(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiSceneRequest request) {
        serviceTokenGuard.requireScope(authorization, "ai.scene.invoke", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.fromHeaders(headers);
        return Result.success(aiApplicationService.invokeInternal(request, idempotencyKey, actor, traceId));
    }

    @PostMapping("/stream-sessions")
    public Result<AiStreamSessionResponse> createStreamSession(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AiStreamCreateRequest request) {
        serviceTokenGuard.requireScope(authorization, "ai.stream.manage", traceId);
        return Result.success(aiApplicationService.createStreamSession(request, idempotencyKey));
    }

    @PostMapping("/stream-sessions/{sessionNo}/chunks")
    public Result<AiStreamSessionResponse> appendChunk(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable String sessionNo, @Valid @RequestBody AiStreamChunkRequest request) {
        serviceTokenGuard.requireScope(authorization, "ai.stream.manage", traceId);
        return Result.success(aiApplicationService.appendChunk(sessionNo, request, traceId, idempotencyKey));
    }
}

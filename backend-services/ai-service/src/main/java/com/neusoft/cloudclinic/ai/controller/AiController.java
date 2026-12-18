package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import com.neusoft.cloudclinic.ai.dto.AiRecordSummaryResponse;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCancelRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamFinalResultResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamFragmentsResponse;
import com.neusoft.cloudclinic.ai.dto.AiStreamReadTokenRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateCreateRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateDisableRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplatePatchRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplatePublishRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateRollbackRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateVersionResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private static final long SSE_TIMEOUT_MILLIS = 120_000L;
    private static final long SSE_POLL_INTERVAL_MILLIS = 250L;
    private static final int SSE_EXECUTOR_CORE_POOL_SIZE = 4;
    private static final int SSE_EXECUTOR_MAX_POOL_SIZE = 16;
    private static final int SSE_EXECUTOR_QUEUE_CAPACITY = 64;
    private static final long SSE_EXECUTOR_KEEP_ALIVE_SECONDS = 60L;

    private final AiApplicationService aiApplicationService;
    private final ThreadPoolExecutor sseExecutor = new ThreadPoolExecutor(
            SSE_EXECUTOR_CORE_POOL_SIZE,
            SSE_EXECUTOR_MAX_POOL_SIZE,
            SSE_EXECUTOR_KEEP_ALIVE_SECONDS,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(SSE_EXECUTOR_QUEUE_CAPACITY),
            daemonThreadFactory("ai-sse-emitter"),
            (runnable, executor) -> {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "AI SSE worker pool is saturated");
            });

    public AiController(AiApplicationService aiApplicationService) {
        this.aiApplicationService = aiApplicationService;
    }

    @PreDestroy
    public void shutdownSseExecutor() {
        sseExecutor.shutdownNow();
    }

    private static ThreadFactory daemonThreadFactory(String namePrefix) {
        AtomicInteger sequence = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, namePrefix + "-" + sequence.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }

    @PostMapping("/scenes/invoke")
    public Result<AiSceneResponse> invoke(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AiSceneRequest request) {
        return Result.success(aiApplicationService.invoke(currentUser, request, idempotencyKey));
    }

    @GetMapping("/records/{recordId}")
    public Result<AiSceneResponse> record(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long recordId) {
        return Result.success(aiApplicationService.record(currentUser, recordId));
    }

    @GetMapping("/records")
    public Result<List<AiRecordSummaryResponse>> records(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) AiScenario scene,
            @RequestParam(required = false) String businessObjectType,
            @RequestParam(required = false) String businessObjectId,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(aiApplicationService.records(currentUser, scene, businessObjectType, businessObjectId, size));
    }

    @GetMapping("/prompt-templates")
    public Result<List<PromptTemplateResponse>> promptTemplates(@CurrentUser CurrentUserInfo currentUser) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.promptTemplates());
    }

    @PostMapping("/prompt-templates")
    public Result<PromptTemplateResponse> createPromptTemplate(
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PromptTemplateCreateRequest request) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.createPromptTemplate(request, idempotencyKey));
    }

    @PatchMapping("/prompt-templates/{templateId}")
    public Result<PromptTemplateResponse> patchPromptTemplate(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long templateId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PromptTemplatePatchRequest request) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.patchPromptTemplate(templateId, request, idempotencyKey));
    }

    @GetMapping("/prompt-templates/{templateId}/versions")
    public Result<List<PromptTemplateVersionResponse>> promptTemplateVersions(
            @CurrentUser CurrentUserInfo currentUser, @PathVariable Long templateId,
            @RequestParam(required = false) PromptTemplateStatus status) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.promptTemplateVersions(templateId, status));
    }

    @PostMapping("/prompt-templates/{templateId}/publish")
    public Result<PromptTemplateResponse> publishPromptTemplate(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long templateId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PromptTemplatePublishRequest request) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.publishPromptTemplate(templateId, request, idempotencyKey));
    }

    @PostMapping("/prompt-templates/{templateId}/rollback")
    public Result<PromptTemplateResponse> rollbackPromptTemplate(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long templateId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PromptTemplateRollbackRequest request) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.rollbackPromptTemplate(templateId, request, idempotencyKey));
    }

    @PostMapping("/prompt-templates/{templateId}/disable")
    public Result<PromptTemplateResponse> disablePromptTemplate(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long templateId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PromptTemplateDisableRequest request) {
        requireAdmin(currentUser);
        return Result.success(aiApplicationService.disablePromptTemplate(templateId, request, idempotencyKey));
    }

    @PostMapping("/stream-sessions")
    public Result<AiStreamSessionResponse> createStreamSession(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AiStreamCreateRequest request) {
        return Result.success(aiApplicationService.createStreamSession(currentUser, request, idempotencyKey));
    }

    @PostMapping("/stream-sessions/{sessionNo}/chunks")
    public Result<AiStreamSessionResponse> appendChunk(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AiStreamChunkRequest request) {
        return Result.success(aiApplicationService.appendChunk(currentUser, sessionNo, request, traceId, idempotencyKey));
    }

    @GetMapping("/stream-sessions/{sessionNo}")
    public Result<AiStreamSessionResponse> streamStatus(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo) {
        return Result.success(aiApplicationService.streamStatus(currentUser, sessionNo));
    }

    @GetMapping("/stream-sessions/{sessionNo}/chunks")
    public Result<List<AiStreamChunkResponse>> streamChunks(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo,
            @RequestParam(required = false) Integer afterSequence) {
        return Result.success(aiApplicationService.streamChunks(currentUser, sessionNo, afterSequence));
    }

    @GetMapping("/stream-sessions/{sessionNo}/fragments")
    public Result<AiStreamFragmentsResponse> streamFragments(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo,
            @RequestParam(required = false) Integer fromSequence,
            @RequestParam(required = false) Integer toSequence,
            @RequestParam(required = false, defaultValue = "true") Boolean includePayload) {
        return Result.success(aiApplicationService.streamFragments(currentUser, sessionNo, fromSequence, toSequence));
    }

    @GetMapping("/stream-sessions/{sessionNo}/final-result")
    public Result<AiStreamFinalResultResponse> finalResult(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo) {
        return Result.success(aiApplicationService.streamFinalResult(currentUser, sessionNo));
    }

    @PostMapping("/stream-sessions/{sessionNo}/read-token")
    public Result<AiStreamSessionResponse> readToken(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) AiStreamReadTokenRequest request) {
        return Result.success(aiApplicationService.renewReadToken(currentUser, sessionNo, request, idempotencyKey));
    }

    @PostMapping("/stream-sessions/{sessionNo}/cancel")
    public Result<AiStreamSessionResponse> cancel(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable String sessionNo,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) AiStreamCancelRequest request) {
        return Result.success(aiApplicationService.cancelStreamSession(currentUser, sessionNo, request, idempotencyKey));
    }

    @GetMapping(path = "/stream-sessions/{sessionNo}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<?> events(@PathVariable String sessionNo,
            @RequestParam(required = false) String streamAccessToken,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        try {
            aiApplicationService.streamStatusWithReadToken(sessionNo, streamAccessToken);
        } catch (BusinessException ex) {
            return ResponseEntity.status(ex.getErrorCode().httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Result.failure(ex.getErrorCode(), ex.getDetailMessage()));
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        AtomicBoolean disconnected = new AtomicBoolean(false);
        emitter.onCompletion(() -> disconnected.set(true));
        emitter.onTimeout(() -> {
            disconnected.set(true);
            emitter.complete();
        });
        emitter.onError(throwable -> disconnected.set(true));
        try {
            sseExecutor.execute(() -> streamEvents(sessionNo, streamAccessToken,
                    parseLastEventId(lastEventId), emitter, disconnected));
        } catch (BusinessException ex) {
            return ResponseEntity.status(ex.getErrorCode().httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Result.failure(ex.getErrorCode(), ex.getDetailMessage()));
        }
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(emitter);
    }

    private void streamEvents(String sessionNo, String streamAccessToken, int lastSequence, SseEmitter emitter,
            AtomicBoolean disconnected) {
        int cursor = Math.max(0, lastSequence);
        long deadline = System.currentTimeMillis() + SSE_TIMEOUT_MILLIS;
        try {
            while (!disconnected.get() && !Thread.currentThread().isInterrupted()
                    && System.currentTimeMillis() < deadline) {
                AiStreamSessionResponse status = aiApplicationService.streamStatusWithReadToken(sessionNo,
                        streamAccessToken);
                if (disconnected.get() || Thread.currentThread().isInterrupted()) {
                    return;
                }
                for (var chunk : aiApplicationService.streamChunksWithReadToken(sessionNo, streamAccessToken,
                        cursor)) {
                    if (disconnected.get() || Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    emitter.send(SseEmitter.event().id(String.valueOf(chunk.sequenceNo()))
                            .name(chunk.finalChunk() ? "final" : chunk.eventType()).data(chunk.content()));
                    cursor = Math.max(cursor, chunk.sequenceNo());
                }
                if (disconnected.get() || Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (status.finalResult() != null) {
                    emitter.send(SseEmitter.event().name("complete").data(status.finalResult()));
                    emitter.complete();
                    return;
                }
                if (status.status().name().equals("FAILED") || status.status().name().equals("CANCELLED")) {
                    emitter.send(SseEmitter.event().name("error").data(status.failureReason()));
                    emitter.complete();
                    return;
                }
                Thread.sleep(SSE_POLL_INTERVAL_MILLIS);
            }
            if (!disconnected.get() && !Thread.currentThread().isInterrupted()) {
                emitter.complete();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            if (!disconnected.get() && !Thread.currentThread().isInterrupted()) {
                emitter.completeWithError(ex);
            }
        }
    }

    private int parseLastEventId(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(lastEventId.trim()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private void requireAdmin(CurrentUserInfo currentUser) {
        String role = currentUser == null ? null : currentUser.getActiveRole();
        if (!"ADMIN".equals(role) && !"ROOT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only administrators can maintain AI prompt templates");
        }
    }
}

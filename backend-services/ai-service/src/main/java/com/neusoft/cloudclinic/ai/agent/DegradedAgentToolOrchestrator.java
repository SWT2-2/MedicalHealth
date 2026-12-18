package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.metrics.AiMetricsRecorder;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.model.AiModelRequest;
import com.neusoft.cloudclinic.ai.model.AiModelResult;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Deterministic degraded execution path for AI agents.
 *
 * <p>When the provider call throws (missing {@code DEEPSEEK_API_KEY}, network outage, provider
 * error) the orchestrator still invokes the exact same audited {@link ToolCallback} instances the
 * model would have been given. Read-only tools therefore keep returning real catalog data and the
 * controlled write tool keeps performing its idempotent downstream call — the only thing that
 * degrades is the natural-language reasoning, which is reported as {@code mode=DEGRADED}.</p>
 */
@Component
public class DegradedAgentToolOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(DegradedAgentToolOrchestrator.class);
    private static final int MAX_FAILURE_LENGTH = 240;
    private static final String DEGRADED_SUMMARY =
            "AI 模型暂不可用，已按确定性流程真实调用已授权的工具完成本轮业务动作，请核对工具返回结果后继续。";

    private final AiModelAdapter aiModelAdapter;
    private final ObjectMapper objectMapper;
    private final AiMetricsRecorder aiMetricsRecorder;

    public DegradedAgentToolOrchestrator(AiModelAdapter aiModelAdapter, ObjectMapper objectMapper) {
        this(aiModelAdapter, objectMapper, AiMetricsRecorder.noop());
    }

    /**
     * Production constructor. The recorder is optional so the {@code @DataJpaTest} + {@code @Import}
     * slices that import this class directly keep working and simply fall back to a no-op recorder.
     */
    @Autowired
    public DegradedAgentToolOrchestrator(AiModelAdapter aiModelAdapter, ObjectMapper objectMapper,
            ObjectProvider<AiMetricsRecorder> aiMetricsRecorderProvider) {
        this(aiModelAdapter, objectMapper,
                aiMetricsRecorderProvider.getIfAvailable(AiMetricsRecorder::noop));
    }

    private DegradedAgentToolOrchestrator(AiModelAdapter aiModelAdapter, ObjectMapper objectMapper,
            AiMetricsRecorder aiMetricsRecorder) {
        this.aiModelAdapter = aiModelAdapter;
        this.objectMapper = objectMapper;
        this.aiMetricsRecorder = aiMetricsRecorder == null ? AiMetricsRecorder.noop() : aiMetricsRecorder;
    }

    /** One deterministic tool invocation used when the provider round is unavailable. */
    public record ToolInvocation(String toolName, Map<String, Object> arguments) {

        public ToolInvocation {
            if (toolName == null || toolName.isBlank()) {
                throw new IllegalArgumentException("toolName is required");
            }
            arguments = arguments == null ? Map.of() : arguments;
        }
    }

    public AiModelResult generateWithTools(AiModelRequest request, List<ToolCallback> toolCallbacks,
            ToolExecutionContext executionContext, List<ToolInvocation> degradedPlan) {
        List<ToolCallback> callbacks = toolCallbacks == null ? List.of() : toolCallbacks;
        ToolExecutionContext context = executionContext == null
                ? new ToolExecutionContext(null, null, null, null)
                : executionContext;
        List<ToolInvocation> plan = degradedPlan == null ? List.of() : degradedPlan;
        String failureReason;
        try {
            AiModelResult result = aiModelAdapter.generateWithTools(request, callbacks,
                    context.asToolContextMap());
            if (result != null) {
                aiMetricsRecorder.record(request.scenario(), result.mode(), result.status());
                return result;
            }
            failureReason = "model adapter returned no result";
            log.warn("AI tool-calling returned no result, using deterministic degraded tool plan scenario={}",
                    request.scenario());
        } catch (RuntimeException ex) {
            failureReason = safeFailure(ex);
            log.warn("AI tool-calling failed, using deterministic degraded tool plan scenario={} reason={}",
                    request.scenario(), failureReason);
        }
        AiModelResult degraded = degradedResult(request, callbacks, context, plan, failureReason);
        aiMetricsRecorder.record(request.scenario(), degraded.mode(), degraded.status());
        return degraded;
    }

    private AiModelResult degradedResult(AiModelRequest request, List<ToolCallback> callbacks,
            ToolExecutionContext context, List<ToolInvocation> plan, String failureReason) {
        Map<String, Object> toolResults = new LinkedHashMap<>();
        for (ToolInvocation invocation : plan) {
            ToolCallback callback = findTool(callbacks, invocation.toolName());
            if (callback == null) {
                continue;
            }
            try {
                String output = callback.call(toJson(invocation.arguments()),
                        new ToolContext(context.asToolContextMap()));
                toolResults.put(invocation.toolName(), readToolResult(output));
            } catch (RuntimeException ex) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("success", false);
                failure.put("error", safeFailure(ex));
                toolResults.put(invocation.toolName(), failure);
                log.warn("Degraded tool invocation failed tool={} reason={}", invocation.toolName(), safeFailure(ex));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("degraded", true);
        result.put("mode", AiCallMode.DEGRADED.name());
        result.put("toolResults", toolResults);
        result.put("summary", DEGRADED_SUMMARY);
        result.put("toolCalls", context.getTraces());

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "fallback");
        metadata.put("model", "deterministic-degraded-tool-orchestrator");
        metadata.put("scenario", request.scenario() == null ? null : request.scenario().name());
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("degraded", true);
        metadata.put("fallbackReason", failureReason);
        metadata.put("toolCalls", context.getTraces());

        return new AiModelResult(result,
                List.of("AI_PROVIDER_UNAVAILABLE: " + failureReason,
                        "已启用确定性工具降级执行，业务可继续，但结果必须人工核对。"),
                metadata, AiCallMode.DEGRADED, AiCallStatus.DEGRADED);
    }

    private ToolCallback findTool(List<ToolCallback> callbacks, String toolName) {
        for (ToolCallback callback : callbacks) {
            if (callback == null) {
                continue;
            }
            try {
                ToolDefinition definition = callback.getToolDefinition();
                if (definition != null && toolName.equals(definition.name())) {
                    return callback;
                }
            } catch (RuntimeException ex) {
                log.warn("Unable to resolve tool definition for degraded plan tool={} reason={}", toolName,
                        safeFailure(ex));
            }
        }
        return null;
    }

    private String toJson(Map<String, Object> arguments) {
        try {
            return objectMapper.writeValueAsString(arguments == null ? Map.of() : arguments);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    private Object readToolResult(String output) {
        if (output == null || output.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(output, Object.class);
        } catch (JsonProcessingException ex) {
            return output;
        }
    }

    private String safeFailure(RuntimeException ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        String sanitized = message.replaceAll("(?i)sk-[a-z0-9_-]+", "sk-***");
        return sanitized.length() > MAX_FAILURE_LENGTH
                ? sanitized.substring(0, MAX_FAILURE_LENGTH)
                : sanitized;
    }
}

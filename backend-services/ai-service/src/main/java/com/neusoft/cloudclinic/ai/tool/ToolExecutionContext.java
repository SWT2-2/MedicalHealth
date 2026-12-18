package com.neusoft.cloudclinic.ai.tool;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable execution context passed through Spring AI {@code ToolContext}.
 *
 * <p>The context is normally placed in the {@code ToolContext} map under
 * {@link #TOOL_CONTEXT_KEY}. The thread-local is only a defensive fallback for callbacks invoked
 * without a tool context and must always be cleared by callers in a {@code finally} block.</p>
 */
public final class ToolExecutionContext {

    public static final String TOOL_CONTEXT_KEY = "cloudclinic.ai.toolExecutionContext";

    private static final ThreadLocal<ToolExecutionContext> CURRENT = new ThreadLocal<>();

    private final CurrentUserInfo currentUser;
    private final String traceId;
    private final String idempotencyKey;
    private final String pendingActionId;
    private final List<ToolCallTrace> traces = Collections.synchronizedList(new ArrayList<>());

    public ToolExecutionContext(CurrentUserInfo currentUser, String traceId, String idempotencyKey,
            String pendingActionId) {
        this.currentUser = currentUser;
        this.traceId = traceId;
        this.idempotencyKey = idempotencyKey;
        this.pendingActionId = pendingActionId;
    }

    public CurrentUserInfo getCurrentUser() {
        return currentUser;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getPendingActionId() {
        return pendingActionId;
    }

    public void recordTrace(ToolCallTrace trace) {
        if (trace != null) {
            traces.add(trace);
        }
    }

    public List<ToolCallTrace> getTraces() {
        synchronized (traces) {
            return List.copyOf(traces);
        }
    }

    public Map<String, Object> asToolContextMap() {
        return Map.of(TOOL_CONTEXT_KEY, this);
    }

    public static ToolExecutionContext current() {
        return CURRENT.get();
    }

    public static void setCurrent(ToolExecutionContext context) {
        if (context == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(context);
        }
    }

    public static void clearCurrent() {
        CURRENT.remove();
    }
}

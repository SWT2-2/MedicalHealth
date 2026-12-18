package com.neusoft.cloudclinic.ai.agent;

import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import java.util.Map;

/**
 * Deterministic business handler behind an {@link AgentToolFactory} tool callback.
 *
 * <p>The arguments are the already-parsed JSON arguments produced by the model, and the execution
 * context carries the trusted actor, trace id and pending action id. Handlers must never trust
 * identity/authority values coming from the argument map.</p>
 */
@FunctionalInterface
public interface AgentToolHandler {

    String handle(Map<String, Object> arguments, ToolExecutionContext executionContext);
}
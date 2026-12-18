package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.tool.AuditingToolCallback;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.Map;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.stereotype.Component;

/**
 * Single construction point for audited Spring AI tool callbacks.
 *
 * <p>Every tool handed to a model must be wrapped by {@link AuditingToolCallback} so that the tool
 * name, the PII-masked arguments, the PII-masked result, the success flag and the duration are
 * recorded in the {@link ToolExecutionContext}. The factory also owns the JSON plumbing so
 * individual agents cannot accidentally bypass the audit decorator.</p>
 */
@Component
public class AgentToolFactory {

    public static final String EMPTY_OBJECT_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";

    private static final TypeReference<Map<String, Object>> ARGUMENT_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public AgentToolFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public AuditingToolCallback audited(ToolCallback delegate) {
        return new AuditingToolCallback(delegate);
    }

    public AuditingToolCallback functionalTool(String name, String description, String inputSchema,
            AgentToolHandler handler) {
        if (handler == null) {
            throw new IllegalArgumentException("agent tool handler is required");
        }
        return audited(new FunctionalToolCallback(name, description,
                inputSchema == null || inputSchema.isBlank() ? EMPTY_OBJECT_SCHEMA : inputSchema, handler));
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "agent tool result serialization failed");
        }
    }

    private Map<String, Object> readArguments(String toolInput, String toolName) {
        if (toolInput == null || toolInput.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode node = objectMapper.readTree(toolInput);
            if (node == null || node.isNull() || !node.isObject()) {
                return Map.of();
            }
            return objectMapper.convertValue(node, ARGUMENT_TYPE);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "invalid JSON arguments for agent tool " + toolName);
        }
    }

    private static ToolExecutionContext resolveContext(ToolContext toolContext) {
        if (toolContext != null && toolContext.getContext() != null) {
            Object candidate = toolContext.getContext().get(ToolExecutionContext.TOOL_CONTEXT_KEY);
            if (candidate instanceof ToolExecutionContext executionContext) {
                return executionContext;
            }
        }
        return ToolExecutionContext.current();
    }

    private final class FunctionalToolCallback implements ToolCallback {

        private final ToolDefinition definition;
        private final ToolMetadata metadata = ToolMetadata.builder().returnDirect(false).build();
        private final AgentToolHandler handler;

        private FunctionalToolCallback(String name, String description, String inputSchema,
                AgentToolHandler handler) {
            this.definition = ToolDefinition.builder()
                    .name(name)
                    .description(description)
                    .inputSchema(inputSchema)
                    .build();
            this.handler = handler;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return metadata;
        }

        @Override
        public String call(String toolInput) {
            return invoke(toolInput, resolveContext(null));
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            return invoke(toolInput, resolveContext(toolContext));
        }

        private String invoke(String toolInput, ToolExecutionContext executionContext) {
            Map<String, Object> arguments = readArguments(toolInput, definition.name());
            String result = handler.handle(arguments, executionContext);
            return result == null ? "{}" : result;
        }
    }
}
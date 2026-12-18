package com.neusoft.cloudclinic.ai.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.config.DeepSeekAiProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.tool.AuditingToolCallback;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

class DeepSeekSpringAiModelAdapterToolCallingTest {

    @Test
    void generateWithToolsExecutesSpringAiToolCallbackThroughToolContextAndMasksPii() {
        ChatModel chatModel = mock(ChatModel.class);
        AtomicReference<Prompt> capturedPrompt = new AtomicReference<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            capturedPrompt.set(prompt);
            assertThat(prompt.getOptions()).isInstanceOf(ToolCallingChatOptions.class);
            ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolCallbacks()).hasSize(1);
            assertThat(options.getToolCallbacks().get(0)).isInstanceOf(AuditingToolCallback.class);
            assertThat(options.getToolContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);

            String arguments = "{\"patientName\":\"张三\",\"phone\":\"13800138000\","
                    + "\"idCard\":\"110101199001011234\",\"medicineCode\":\"MED-001\","
                    + "\"longNote\":\"" + "x".repeat(700) + "\"}";
            AssistantMessage assistantMessage = AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "searchMedicines",
                            arguments)))
                    .build();
            ChatResponse toolCallResponse = new ChatResponse(List.of(new Generation(assistantMessage)));
            ToolExecutionResult executionResult = DefaultToolCallingManager.builder().build()
                    .executeToolCalls(prompt, toolCallResponse);
            assertThat(executionResult.conversationHistory()).isNotEmpty();
            return new ChatResponse(List.of(new Generation(
                    new AssistantMessage("{\"toolResult\":\"ok\",\"summary\":\"candidates returned\"}"))));
        });

        DeepSeekAiProperties properties = properties();
        RecordingToolCallback delegate = new RecordingToolCallback();
        AuditingToolCallback auditingCallback = new AuditingToolCallback(delegate);
        assertThat(auditingCallback.getToolDefinition()).isSameAs(delegate.getToolDefinition());
        assertThat(auditingCallback.getToolMetadata()).isSameAs(delegate.getToolMetadata());

        DeepSeekSpringAiModelAdapter adapter = new DeepSeekSpringAiModelAdapter(
                boundary(), properties, new ObjectMapper(), chatModel);
        CurrentUserInfo currentUser = new CurrentUserInfo(9L, "DOCTOR", Set.of("DOCTOR"), null, 42L,
                null, null, "default", 1L, 1L);
        ToolExecutionContext executionContext = new ToolExecutionContext(currentUser, "trace-1", "idem-1",
                "pending-1");
        Map<String, Object> toolContext = new LinkedHashMap<>(executionContext.asToolContextMap());
        AiModelRequest request = new AiModelRequest(AiScenario.PRESCRIPTION_ASSISTANT,
                "你是处方助手，请调用工具查询药品。", "prescription-assistant-v1",
                Map.of("symptoms", "咳嗽低热"), Map.of("hit", true, "hits", List.of()));

        AiModelResult result = adapter.generateWithTools(request, List.of(auditingCallback), toolContext);

        assertThat(result.mode()).isEqualTo(AiCallMode.SPRING_AI);
        assertThat(result.status()).isEqualTo(AiCallStatus.SUCCEEDED);
        assertThat(result.result().get("toolResult")).isEqualTo("ok");
        assertThat(capturedPrompt.get().getContents())
                .doesNotContain("请只返回一个 JSON object")
                .contains("你是处方助手", "咳嗽低热");
        assertThat(delegate.receivedInput()).contains("patientName");
        assertThat(delegate.receivedToolContext()).isNotNull();
        assertThat(delegate.receivedToolContext().getContext().get(ToolExecutionContext.TOOL_CONTEXT_KEY))
                .isSameAs(executionContext);
        assertThat(delegate.receivedToolContext().getContext().get(ToolExecutionContext.TOOL_CONTEXT_KEY))
                .isInstanceOf(ToolExecutionContext.class);
        ToolExecutionContext received = (ToolExecutionContext) delegate.receivedToolContext().getContext()
                .get(ToolExecutionContext.TOOL_CONTEXT_KEY);
        assertThat(received.getCurrentUser()).isSameAs(currentUser);
        assertThat(received.getTraceId()).isEqualTo("trace-1");
        assertThat(received.getIdempotencyKey()).isEqualTo("idem-1");
        assertThat(received.getPendingActionId()).isEqualTo("pending-1");

        List<ToolCallTrace> traces = executionContext.getTraces();
        assertThat(traces).hasSize(1);
        ToolCallTrace trace = traces.get(0);
        assertThat(trace.toolName()).isEqualTo("searchMedicines");
        assertThat(trace.success()).isTrue();
        assertThat(trace.durationMs()).isGreaterThanOrEqualTo(0L);
        assertThat(trace.argumentsSummary())
                .doesNotContain("张三", "13800138000", "110101199001011234")
                .contains("张*", "138****8000", "110101********1234");
        assertThat(trace.argumentsSummary().length()).isLessThanOrEqualTo(512);
        assertThat(trace.resultSummary())
                .doesNotContain("张三", "13800138000", "110101199001011234")
                .contains("张*", "138****8000", "110101********1234");
        assertThat(trace.resultSummary().length()).isLessThanOrEqualTo(512);
        assertThat(trace.resultSummary()).endsWith("...");

        @SuppressWarnings("unchecked")
        List<ToolCallTrace> resultTraces = (List<ToolCallTrace>) result.result().get("toolCalls");
        assertThat(resultTraces).containsExactly(trace);
        assertThat(result.metadata()).containsKey("toolCalls");
        assertThat(result.metadata().get("toolCallingEnabled")).isEqualTo(true);
        assertThat(ToolExecutionContext.current()).isNull();
        System.out.println("tool-calling normal-path: toolName=" + trace.toolName()
                + ", success=" + trace.success() + ", durationMs=" + trace.durationMs()
                + ", argumentsSummary=" + trace.argumentsSummary());
    }

    private DeepSeekAiProperties properties() {
        DeepSeekAiProperties properties = new DeepSeekAiProperties();
        properties.setEnabled(true);
        properties.setApiKey("test-api-key");
        properties.setBaseUrl("https://example.invalid");
        properties.setModel("deepseek-chat");
        properties.setTemperature(0.2);
        properties.setMaxTokens(1600);
        return properties;
    }

    @SuppressWarnings("unchecked")
    private SpringAiBoundary boundary() {
        ObjectProvider<ChatClient.Builder> chatClientBuilder = mock(ObjectProvider.class);
        ObjectProvider<EmbeddingModel> embeddingModel = mock(ObjectProvider.class);
        ObjectProvider<VectorStore> vectorStore = mock(ObjectProvider.class);
        return new SpringAiBoundary(chatClientBuilder, embeddingModel, vectorStore);
    }

    private static final class RecordingToolCallback implements ToolCallback {

        private final ToolDefinition definition = ToolDefinition.builder()
                .name("searchMedicines")
                .description("Search medicines from catalog")
                .inputSchema("{\"type\":\"object\",\"properties\":{\"medicineCode\":{\"type\":\"string\"}}}")
                .build();
        private final ToolMetadata metadata = ToolMetadata.builder().returnDirect(false).build();
        private String receivedInput;
        private ToolContext receivedToolContext;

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
            throw new AssertionError("call(String) must not be used when ToolContext is provided");
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            this.receivedInput = toolInput;
            this.receivedToolContext = toolContext;
            assertThat(toolContext).isNotNull();
            assertThat(toolContext.getContext()).containsKey(ToolExecutionContext.TOOL_CONTEXT_KEY);
            return "{\"patientName\":\"张三\",\"phone\":\"13800138000\","
                    + "\"idCard\":\"110101199001011234\",\"status\":\"FOUND\","
                    + "\"note\":\"" + "y".repeat(700) + "\"}";
        }

        private String receivedInput() {
            return receivedInput;
        }

        private ToolContext receivedToolContext() {
            return receivedToolContext;
        }
    }
}

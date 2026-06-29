package com.neusoft.cloudclinic.ai.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.config.DeepSeekAiProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import io.micrometer.observation.ObservationRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "cloudclinic.ai.deepseek", name = "enabled", havingValue = "true")
public class DeepSeekSpringAiModelAdapter implements AiModelAdapter {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final SpringAiBoundary springAiBoundary;
    private final DeepSeekAiProperties properties;
    private final ObjectMapper objectMapper;
    private final OpenAiChatModel chatModel;
    private final ChatClient chatClient;

    public DeepSeekSpringAiModelAdapter(SpringAiBoundary springAiBoundary, DeepSeekAiProperties properties,
            ObjectMapper objectMapper) {
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cloudclinic.ai.deepseek.api-key is required");
        }
        this.springAiBoundary = springAiBoundary;
        this.properties = properties;
        this.objectMapper = objectMapper;
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(properties.getBaseUrl())
                .apiKey(properties.getApiKey())
                .completionsPath(properties.getChatCompletionsPath())
                .embeddingsPath("/embeddings")
                .build();
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(properties.getModel())
                .temperature(properties.getTemperature())
                .maxTokens(properties.getMaxTokens())
                .build();
        this.chatModel = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(options)
                .toolCallingManager(DefaultToolCallingManager.builder().build())
                .retryTemplate(RetryTemplate.defaultInstance())
                .observationRegistry(ObservationRegistry.NOOP)
                .build();
        this.chatClient = ChatClient.builder(this.chatModel)
                .defaultOptions(options)
                .build();
    }

    @Override
    public AiModelResult generate(AiModelRequest request) {
        String content = chatClient.prompt(prompt(request)).call().content();
        return resultFromContent(request, content);
    }

    @Override
    public AiModelResult stream(AiModelRequest request, Consumer<String> chunkConsumer) {
        StringBuilder finalText = new StringBuilder();
        chatClient.prompt(prompt(request))
                .stream()
                .chatResponse()
                .map(this::contentOf)
                .filter(chunk -> chunk != null && !chunk.isBlank())
                .doOnNext(chunk -> {
                    finalText.append(chunk);
                    chunkConsumer.accept(chunk);
                })
                .blockLast();
        return resultFromContent(request, finalText.toString());
    }

    private Prompt prompt(AiModelRequest request) {
        return new Prompt(promptText(request));
    }

    private String promptText(AiModelRequest request) {
        String renderedPrompt = springAiBoundary.renderPrompt(request.promptTemplate(), request.input());
        return renderedPrompt + "\n\n"
                + "请只返回一个 JSON object，不要 Markdown，不要代码块。"
                + "JSON 字段必须贴合场景 " + request.scenario().name() + "。"
                + "输入快照如下：" + safeJson(request.input()) + "\n"
                + "知识库 RAG 上下文如下。若 hit=true，回答必须结合 hits 中的知识片段，并在结果中保留依据摘要；"
                + "若 hit=false，则说明未命中知识库，不得伪造依据：" + safeJson(request.ragContext());
    }

    private AiModelResult resultFromContent(AiModelRequest request, String content) {
        Map<String, Object> result = parseJsonObject(content);
        result.putIfAbsent("streamFinal", content);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "deepseek");
        metadata.put("springAiBoundary", springAiBoundary.metadata(getClass().getSimpleName()));
        metadata.put("model", properties.getModel());
        metadata.put("baseUrl", properties.getBaseUrl());
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("scenario", request.scenario().name());
        metadata.put("ragContextUsed", Boolean.TRUE.equals(request.ragContext().get("hit")));
        return new AiModelResult(result, List.of(), metadata, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED);
    }

    private String contentOf(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private String safeJson(Map<String, Object> input) {
        try {
            return objectMapper.writeValueAsString(input == null ? Map.of() : input);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    private Map<String, Object> parseJsonObject(String content) {
        if (content == null || content.isBlank()) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "DeepSeek returned empty content");
        }
        String normalized = stripFence(content.trim());
        try {
            return objectMapper.readValue(normalized, MAP_TYPE);
        } catch (JsonProcessingException e) {
            Map<String, Object> parsedTextResult = new LinkedHashMap<>();
            parsedTextResult.put("summary", normalized);
            parsedTextResult.put("rawText", normalized);
            parsedTextResult.put("parseWarning", "MODEL_RETURNED_NON_JSON");
            return parsedTextResult;
        }
    }

    private String stripFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        String stripped = text.replaceFirst("^```[a-zA-Z]*\\s*", "");
        return stripped.replaceFirst("\\s*```$", "").trim();
    }
}

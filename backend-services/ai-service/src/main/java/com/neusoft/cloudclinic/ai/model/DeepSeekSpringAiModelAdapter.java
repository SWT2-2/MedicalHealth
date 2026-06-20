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
import org.springframework.ai.chat.messages.UserMessage;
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
    }

    @Override
    public AiModelResult generate(AiModelRequest request) {
        String renderedPrompt = springAiBoundary.renderPrompt(request.promptTemplate(), request.input());
        String prompt = renderedPrompt + "\n\n"
                + "请只返回一个 JSON object，不要 Markdown，不要代码块。"
                + "JSON 字段必须贴合场景 " + request.scenario().name() + "。"
                + "输入快照如下：" + safeJson(request.input());
        String content = chatModel.call(new Prompt(new UserMessage(prompt))).getResult().getOutput().getText();
        Map<String, Object> result = parseJsonObject(content);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "deepseek");
        metadata.put("springAiBoundary", springAiBoundary.metadata(getClass().getSimpleName()));
        metadata.put("model", properties.getModel());
        metadata.put("baseUrl", properties.getBaseUrl());
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("scenario", request.scenario().name());
        return new AiModelResult(result, List.of(), metadata, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED);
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
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("summary", normalized);
            fallback.put("rawText", normalized);
            fallback.put("parseWarning", "MODEL_RETURNED_NON_JSON");
            return fallback;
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

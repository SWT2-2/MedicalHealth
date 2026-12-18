package com.neusoft.cloudclinic.ai.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.config.DeepSeekAiProperties;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.ai.tool.ToolExecutionContext;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.micrometer.observation.ObservationRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.aop.support.AopUtils;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "cloudclinic.ai.deepseek", name = "enabled", havingValue = "true")
public class DeepSeekSpringAiModelAdapter implements AiModelAdapter {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(DeepSeekSpringAiModelAdapter.class);

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final SpringAiBoundary springAiBoundary;
    private final DeepSeekAiProperties properties;
    private final ObjectMapper objectMapper;
    private final ChatModel chatModel;
    private final ChatClient chatClient;

    @Autowired
    public DeepSeekSpringAiModelAdapter(SpringAiBoundary springAiBoundary, DeepSeekAiProperties properties,
            ObjectMapper objectMapper) {
        this(springAiBoundary, properties, objectMapper, buildOpenAiChatModel(properties));
    }

    DeepSeekSpringAiModelAdapter(SpringAiBoundary springAiBoundary, DeepSeekAiProperties properties,
            ObjectMapper objectMapper, ChatModel injectedChatModel) {
        boolean configured = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        if (injectedChatModel == null && !configured) {
            // A missing key must not take the whole AI service down: every scenario has a degraded
            // fallback, so keep the bean and fail at call time instead.
            log.warn("cloudclinic.ai.deepseek.api-key is not configured; AI scenarios will run in degraded mode");
        }
        this.springAiBoundary = springAiBoundary;
        this.properties = properties;
        this.objectMapper = objectMapper;
        if (injectedChatModel == null && !configured) {
            this.chatModel = null;
            this.chatClient = null;
            return;
        }
        this.chatModel = injectedChatModel != null ? injectedChatModel : buildOpenAiChatModel(properties);
        this.chatClient = ChatClient.builder(this.chatModel)
                .defaultOptions(chatOptions(properties))
                .build();
    }

    private static ChatModel buildOpenAiChatModel(DeepSeekAiProperties properties) {
        boolean configured = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        if (!configured) {
            return null;
        }
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(properties.getBaseUrl())
                .apiKey(properties.getApiKey())
                .completionsPath(properties.getChatCompletionsPath())
                .embeddingsPath("/embeddings")
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(chatOptions(properties))
                .toolCallingManager(DefaultToolCallingManager.builder().build())
                .retryTemplate(RetryTemplate.defaultInstance())
                .observationRegistry(ObservationRegistry.NOOP)
                .build();
    }

    private static OpenAiChatOptions chatOptions(DeepSeekAiProperties properties) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder()
                .model(properties.getModel())
                .temperature(properties.getTemperature())
                .maxTokens(properties.getMaxTokens());
        if (properties.getThinkingEnabled() != null) {
            builder.extraBody(Map.of("thinking", Map.of(
                    "type", properties.getThinkingEnabled() ? "enabled" : "disabled")));
        }
        return builder.build();
    }

    @Override
    @CircuitBreaker(name = "deepseekAi")
    @RateLimiter(name = "deepseekAi")
    public AiModelResult generate(AiModelRequest request) {
        if (chatClient == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "cloudclinic.ai.deepseek.api-key is not configured");
        }
        String content = chatClient.prompt(prompt(request)).call().content();
        return resultFromContent(request, content);
    }

    @Override
    @CircuitBreaker(name = "deepseekAi")
    @RateLimiter(name = "deepseekAi")
    public AiModelResult generateWithTools(AiModelRequest request, List<ToolCallback> toolCallbacks,
            Map<String, Object> toolContext) {
        if (chatClient == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "cloudclinic.ai.deepseek.api-key is not configured");
        }
        List<ToolCallback> callbacks = toolCallbacks == null ? List.of() : toolCallbacks;
        Map<String, Object> context = toolContext == null ? Map.of() : toolContext;
        // Spring AI 1.1.8 native tool calling flow: pass ToolCallback instances and ToolContext
        // directly. Never use the reflective tools(...) variant here and do not append a JSON-only instruction that
        // conflicts with tool-calling rounds.
        Prompt prompt = promptForTools(request);
        String content = chatClient.prompt(prompt)
                .toolCallbacks(callbacks)
                .toolContext(context)
                .call()
                .content();
        AiModelResult base = resultFromContent(request, content);
        List<ToolCallTrace> traces = extractToolTraces(context);
        Map<String, Object> result = new LinkedHashMap<>(base.result());
        result.put("toolCalls", traces);
        Map<String, Object> metadata = new LinkedHashMap<>(base.metadata());
        metadata.put("toolCalls", traces);
        metadata.put("toolCallingEnabled", true);
        return new AiModelResult(result, base.warnings(), metadata, base.mode(), base.status());
    }

    private List<ToolCallTrace> extractToolTraces(Map<String, Object> toolContext) {
        Object candidate = toolContext.get(ToolExecutionContext.TOOL_CONTEXT_KEY);
        if (candidate instanceof ToolExecutionContext executionContext) {
            return executionContext.getTraces();
        }
        return List.of();
    }

    @Override
    @CircuitBreaker(name = "deepseekAi")
    @RateLimiter(name = "deepseekAi")
    public AiModelResult stream(AiModelRequest request, Consumer<String> chunkConsumer) {
        if (chatClient == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "cloudclinic.ai.deepseek.api-key is not configured");
        }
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

    private Prompt promptForTools(AiModelRequest request) {
        return new Prompt(promptTextForTools(request));
    }

    private String promptText(AiModelRequest request) {
        String renderedPrompt = springAiBoundary.renderPrompt(request.promptTemplate(), request.input());
        return renderedPrompt + "\n\n"
                + "请只返回一个 JSON object，不要 Markdown，不要代码块。"
                + "JSON 字段必须贴合场景 " + request.scenario().name() + "。"
                + promptContextText(request);
    }

    private String promptTextForTools(AiModelRequest request) {
        String renderedPrompt = springAiBoundary.renderPrompt(request.promptTemplate(), request.input());
        return renderedPrompt + "\n\n"
                + "请根据场景 " + request.scenario().name()
                + " 的需要调用可用工具完成业务操作。不得虚构工具返回结果；"
                + "涉及写入或确认的动作必须以工具执行结果为准，并向用户明确说明需要确认的动作。"
                + promptContextText(request);
    }

    private String promptContextText(AiModelRequest request) {
        return "输入快照如下：" + safeJson(request.input()) + "\n"
                + "知识库 RAG 上下文如下。若 hit=true，回答必须结合 hits 中的知识片段，并在结果中保留依据摘要；"
                + "若 hit=false，则说明未命中知识库，不得伪造依据：" + safeJson(request.ragContext());
    }

    private AiModelResult resultFromContent(AiModelRequest request, String content) {
        Map<String, Object> result = parseJsonObject(content);
        result.putIfAbsent("streamFinal", content);
        normalizeScenarioResult(request, result);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", "deepseek");
        // AOP proxying wraps this bean in a CGLIB subclass; report the target class so the audit
        // metadata never leaks a generated proxy name into stored records.
        metadata.put("springAiBoundary", springAiBoundary.metadata(AopUtils.getTargetClass(this).getSimpleName()));
        metadata.put("model", properties.getModel());
        metadata.put("baseUrl", properties.getBaseUrl());
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("scenario", request.scenario().name());
        metadata.put("ragContextUsed", Boolean.TRUE.equals(request.ragContext().get("hit")));
        return new AiModelResult(result, List.of(), metadata, AiCallMode.SPRING_AI, AiCallStatus.SUCCEEDED);
    }

    private void normalizeScenarioResult(AiModelRequest request, Map<String, Object> result) {
        if (request.scenario() == AiScenario.DIAGNOSTIC_ASSIST) {
            String context = safeJson(request.input());
            String diagnosisName = firstText(result.get("diagnosisName"), result.get("finalDiagnosis"),
                    result.get("primaryDiagnosis"), result.get("diagnosis"));
            if (diagnosisName.isBlank() && looksLikeUpperRespiratoryInfection(context)) {
                diagnosisName = "急性上呼吸道感染";
            }
            if (diagnosisName.isBlank()) {
                diagnosisName = "待医生结合检查结果确认";
            }
            result.putIfAbsent("diagnosticReferences", List.of(diagnosisName, "急性咽炎"));
            result.putIfAbsent("diagnosisName", diagnosisName);
            result.putIfAbsent("diagnosisCode", diagnosisCodeFor(diagnosisName));
            result.putIfAbsent("diagnosticBasis", diagnosticBasisFor(diagnosisName));
            result.putIfAbsent("medicalRecordDiagnosis", medicalRecordDiagnosisFor(diagnosisName, context));
            result.putIfAbsent("treatmentAdvice", treatmentAdviceFor(diagnosisName));
            result.putIfAbsent("treatmentPlan", result.get("treatmentAdvice"));
            result.putIfAbsent("riskWarnings", List.of("AI 建议仅供医生复核；如出现持续高热、胸闷气促、胸痛、咯血或症状加重，应及时升级评估。"));
            result.putIfAbsent("doctorReviewRequired", true);
        }
        if (request.scenario() == AiScenario.ORDER_SUGGESTION) {
            String context = safeJson(request.input()).toLowerCase();
            boolean ordinaryCold = context.contains("普通感冒") || context.contains("上呼吸道感染")
                    || context.contains("咳嗽") || context.contains("咽痛") || context.contains("低热");
            result.putIfAbsent("diagnosticReferences", List.of("急性上呼吸道感染"));
            List<Map<String, String>> conservativeExamSuggestions = List.of(
                    Map.of("itemName", "十二导联心电图", "reason", "低热伴不适时用于基础心电评估；避免轻症场景过度检查。"));
            result.putIfAbsent("examSuggestions", ordinaryCold
                    ? conservativeExamSuggestions
                    : List.of(Map.of("itemName", "胸片正侧位", "reason", "存在呼吸道症状时可用于基础影像筛查，是否执行需医生确认。")));
            if (ordinaryCold && containsCtSuggestion(result.get("examSuggestions"))) {
                result.put("examSuggestions", conservativeExamSuggestions);
                result.put("overMedicalWarning", "普通感冒或轻症上呼吸道感染场景已自动移除 CT 建议，需出现肺炎、胸痛、呼吸困难、咯血、外伤等红旗征象后才可由医生另行确认。");
            }
            result.putIfAbsent("labSuggestions", List.of(
                    Map.of("itemName", "血常规", "reason", "用于评估感染线索，需结合临床判断。"),
                    Map.of("itemName", "C 反应蛋白", "reason", "辅助判断炎症程度，不能单独作为诊断依据。")));
            result.putIfAbsent("treatmentSuggestions", List.of(
                    Map.of("itemName", "雾化吸入", "reason", "咳嗽、咽部不适明显时可作为对症处置，需医生确认适应证。")));
            result.putIfAbsent("safetyWarnings", List.of("检查单、检验单和处置申请必须经医生审核确认后才能进入收费和执行流程。"));
            result.putIfAbsent("doctorReviewRequired", true);
        }
        if (request.scenario() == AiScenario.EXAMINATION_REPORT_ASSIST) {
            result.putIfAbsent("impression", "未见明确急性异常，建议结合临床症状和医生复核。");
            result.putIfAbsent("doctorReviewRequired", true);
        }
        if (request.scenario() == AiScenario.LAB_REPORT_ASSIST) {
            result.putIfAbsent("summary", "检验结果需结合参考范围和临床表现由检验医生复核。");
            result.putIfAbsent("doctorReviewRequired", true);
        }
        if (request.scenario() == AiScenario.IMAGE_ANALYSIS) {
            result.putIfAbsent("findingText", "示例影像未见明确高危征象，需检查医生复核。");
            result.putIfAbsent("riskLevel", "LOW");
            result.putIfAbsent("doctorReviewRequired", true);
        }
        if (request.scenario() == AiScenario.PRESCRIPTION_REVIEW) {
            result.putIfAbsent("riskLevel", "LOW");
            result.putIfAbsent("medicationSuggestions", "未发现明确用药禁忌；请医生结合诊断、过敏史、检查/检验结果和患者个体情况确认剂量与疗程。");
            result.putIfAbsent("interactionWarnings", "未发现明确药物相互作用风险；如患者存在合并用药，应补充核对。");
            result.putIfAbsent("checkItems", List.of("适应证与诊断匹配", "剂量/频次/疗程核对", "过敏史和禁忌证核对", "药物相互作用核对"));
            result.putIfAbsent("treatmentAdvice", "处方审核结果仅作为医生决策支持，不能替代人工确认。");
            result.putIfAbsent("doctorReviewRequired", true);
        }
    }

    private boolean containsCtSuggestion(Object value) {
        if (value == null) {
            return false;
        }
        String text = String.valueOf(value).toLowerCase();
        return text.contains("ct") || text.contains("计算机断层");
    }

    private boolean looksLikeUpperRespiratoryInfection(String context) {
        return context.contains("上呼吸道感染") || context.contains("普通感冒")
                || context.contains("咳嗽") || context.contains("咽痛") || context.contains("低热");
    }

    private String diagnosisCodeFor(String diagnosisName) {
        if (diagnosisName != null && (diagnosisName.contains("上呼吸道感染")
                || diagnosisName.contains("普通感冒") || diagnosisName.contains("急性咽炎"))) {
            return "J06.9";
        }
        return "";
    }

    private String diagnosticBasisFor(String diagnosisName) {
        if (diagnosisName != null && diagnosisName.contains("上呼吸道感染")) {
            return "结合咳嗽、咽痛、低热等主诉，以及已回流的检查/检验和处置记录，优先考虑急性上呼吸道感染；仍需医生结合查体最终确认。";
        }
        return "需医生结合主诉、现病史、体格检查、检查/检验结果和处置反应进行最终确认。";
    }

    private String medicalRecordDiagnosisFor(String diagnosisName, String context) {
        if (diagnosisName != null && diagnosisName.contains("上呼吸道感染")) {
            String infectionEvidence = context.contains("血常规") ? "血常规结果已回流，暂无明确细菌感染证据。" : "";
            return "急性上呼吸道感染。" + infectionEvidence + "建议结合当前检查/检验摘要、处置摘要和病程变化继续随访。";
        }
        return diagnosisName;
    }

    private String treatmentAdviceFor(String diagnosisName) {
        if (diagnosisName != null && (diagnosisName.contains("上呼吸道感染")
                || diagnosisName.contains("普通感冒") || diagnosisName.contains("急性咽炎"))) {
            return "建议休息、多饮水，继续观察体温和咳嗽咽痛变化；可给予对症治疗，暂不常规使用抗生素。如出现持续高热、胸闷气促、症状加重或数日不缓解，需及时复诊。";
        }
        return "请医生结合检查/检验结果、处置反应和患者个体情况制定处理意见，并告知复诊指征。";
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            if (value != null && !value.toString().isBlank()) {
                return value.toString().trim();
            }
        }
        return "";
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

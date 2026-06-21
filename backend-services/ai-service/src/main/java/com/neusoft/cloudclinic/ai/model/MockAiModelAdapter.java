package com.neusoft.cloudclinic.ai.model;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "cloudclinic.ai.mock", name = "enabled", havingValue = "true")
public class MockAiModelAdapter implements AiModelAdapter {

    private final SpringAiBoundary springAiBoundary;

    public MockAiModelAdapter(SpringAiBoundary springAiBoundary) {
        this.springAiBoundary = springAiBoundary;
    }

    @Override
    public AiModelResult generate(AiModelRequest request) {
        String renderedPrompt = springAiBoundary.renderPrompt(request.promptTemplate(), request.input())
                + "\n知识库 RAG 上下文：" + request.ragContext();
        Map<String, Object> result = new LinkedHashMap<>();
        switch (request.scenario()) {
            case TRIAGE -> {
                result.put("recommendedDepartmentName", "呼吸内科");
                result.put("urgency", "MEDIUM");
                result.put("summary", "根据主诉建议优先呼吸内科评估，医生确认后再进入挂号。");
            }
            case PRE_CONSULTATION_CHAT -> {
                result.put("nextQuestion", "请补充症状持续时间、体温和既往过敏史。");
                result.put("canProceedToTriage", true);
            }
            case DIAGNOSTIC_ASSIST -> {
                result.put("diagnosticSuggestions", List.of("上呼吸道感染", "急性支气管炎待排"));
                result.put("doctorReviewRequired", true);
            }
            case ORDER_SUGGESTION -> {
                result.put("examSuggestions", List.of("血常规"));
                result.put("treatmentSuggestions", List.of("雾化治疗按需评估"));
            }
            case PRESCRIPTION_REVIEW -> {
                result.put("riskLevel", "LOW");
                result.put("suggestions", List.of("确认过敏史后可由医生决定是否继续开具"));
                result.put("reviewStatus", "READY_FOR_CONFIRM");
            }
            case MEDICAL_RECORD_DRAFT -> {
                result.put("chiefComplaint", "咳嗽三天");
                result.put("presentIllness", "咳嗽伴低热，需医生确认细节。");
                result.put("diagnosis", "上呼吸道感染待确认");
            }
            case EXAMINATION_REPORT_ASSIST -> {
                result.put("reportType", "EXAMINATION");
                result.put("preliminaryFindings", List.of("胸部影像未见明确急性异常征象", "建议结合临床症状复核"));
                result.put("impression", "AI 初步检查报告仅供检查医生复核");
                result.put("doctorReviewRequired", true);
            }
            case LAB_REPORT_ASSIST -> {
                result.put("reportType", "LAB_TEST");
                result.put("abnormalIndicators", List.of("白细胞计数接近参考范围上限"));
                result.put("interpretation", "AI 初步检验报告提示轻度炎症可能，需检验医生结合样本质量复核");
                result.put("doctorReviewRequired", true);
            }
            case IMAGE_ANALYSIS -> {
                result.put("analysisType", "IMAGE");
                result.put("bodyPart", "胸部");
                result.put("findings", List.of("未识别明显占位性病变", "图像质量满足教学演示分析"));
                result.put("overlayHints", List.of("肺野区域", "纵隔区域"));
                result.put("confidence", "MOCK_STABLE");
                result.put("doctorReviewRequired", true);
            }
            case SCHEDULE_SUGGESTION -> {
                result.put("suggestionType", "OUTPATIENT_SCHEDULE");
                result.put("strategy", "平衡医生接诊能力、历史就诊量和号源冗余，生成待管理员确认的排班草案。");
                result.put("recommendedSlots", List.of("MORNING", "AFTERNOON"));
                result.put("conflictPolicy", "APPLY_AFTER_RECHECK");
                result.put("adminReviewRequired", true);
            }
            default -> throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported ai scenario");
        }
        if (Boolean.TRUE.equals(request.ragContext().get("hit"))) {
            result.put("ragReferences", request.ragContext().get("hits"));
            result.put("ragGrounded", true);
        }

        List<String> warnings = new ArrayList<>();
        if (request.degraded()) {
            warnings.add("AI_DEGRADED_MOCK_FALLBACK");
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", request.degraded() ? "degraded-mock" : "spring-ai-mock-adapter");
        metadata.put("springAiBoundary", springAiBoundary.metadata(getClass().getSimpleName()));
        metadata.put("renderedPromptChecksumSource", renderedPrompt);
        metadata.put("promptVersion", request.promptVersion());
        metadata.put("scenario", request.scenario().name());
        metadata.put("ragContextUsed", Boolean.TRUE.equals(request.ragContext().get("hit")));
        return new AiModelResult(result, warnings, metadata,
                request.degraded() ? com.neusoft.cloudclinic.ai.domain.AiCallMode.DEGRADED
                        : com.neusoft.cloudclinic.ai.domain.AiCallMode.MOCK,
                request.degraded() ? com.neusoft.cloudclinic.ai.domain.AiCallStatus.DEGRADED
                        : com.neusoft.cloudclinic.ai.domain.AiCallStatus.SUCCEEDED);
    }
}

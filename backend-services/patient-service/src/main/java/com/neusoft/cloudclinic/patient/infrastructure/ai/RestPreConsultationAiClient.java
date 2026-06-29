package com.neusoft.cloudclinic.patient.infrastructure.ai;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.patient.domain.AiCallStatus;
import com.neusoft.cloudclinic.patient.domain.TriageUrgency;
import com.neusoft.cloudclinic.patient.dto.RecommendedDoctorSnapshot;
import com.neusoft.cloudclinic.patient.infrastructure.catalog.CatalogClient.CatalogDepartmentSnapshot;
import com.neusoft.cloudclinic.patient.infrastructure.catalog.CatalogClient.CatalogDoctorSnapshot;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class RestPreConsultationAiClient implements PreConsultationAiClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {
    };

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public RestPreConsultationAiClient(@Qualifier("aiRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.restClient = restClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    @Override
    public AiFollowUpResponse askFollowUp(AiFollowUpRequest request) {
        AiSceneResponse response = invoke("PRE_CONSULTATION_CHAT", "PRE_CONSULTATION",
                String.valueOf(request.sessionId()), request.patientId(), null, Map.of(
                        "sessionId", request.sessionId(),
                        "messages", request.messages()));
        Map<String, Object> result = response.result();
        String answer = text(result, "nextQuestion", text(result, "answer", text(result, "summary",
                "请继续补充症状持续时间、体温和既往用药过敏史。")));
        String summary = text(result, "conversationSummary", text(result, "summary", answer));
        return new AiFollowUpResponse(answer, summary, String.valueOf(response.aiRecordId()),
                ragSummary(response), response.promptVersion(), status(response), degradedReason(response));
    }

    @Override
    public AiTriageResponse triage(AiTriageRequest request) {
        AiSceneResponse response = invoke("TRIAGE", "PRE_CONSULTATION", String.valueOf(request.sessionId()),
                request.patientId(), null, triageInput(request));
        Map<String, Object> result = response.result();
        String modelDepartmentName = text(result, "recommendedDepartmentName",
                text(result, "departmentName", firstDepartmentName(request)));
        CatalogDepartmentSnapshot department = chooseDepartment(request, modelDepartmentName);
        String departmentName = department.name();
        Long departmentId = department.departmentId();
        List<RecommendedDoctorSnapshot> doctors = doctors(request, departmentId, departmentName);
        return new AiTriageResponse(departmentId, departmentName, doctors,
                text(result, "reason", text(result, "recommendationReason", "AI 根据症状和科室知识给出分诊建议。")),
                urgency(result), text(result, "suggestedVisitType", "普通门诊"),
                text(result, "summary", departmentName + " 优先评估，挂号后由医生确认。"),
                String.valueOf(response.aiRecordId()), ragSummary(response), response.promptVersion(),
                status(response), degradedReason(response));
    }

    private AiSceneResponse invoke(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input) {
        String traceId = UUID.randomUUID().toString();
        String token = serviceTokenProvider.generateToken("patient-service", "ai-service",
                "ai.scene.invoke", traceId, "default");
        Map<String, Object> body = restClient.post()
                .uri("/api/internal/ai/scenes/invoke")
                .header("Authorization", "Bearer " + token)
                .header("X-Trace-Id", traceId)
                .header("X-Caller-Service", "patient-service")
                .header("X-Service-Scope", "ai.scene.invoke")
                .header("Idempotency-Key", "patient-ai:" + scenario + ":" + businessId + ":" + traceId)
                .body(new AiSceneInvokeRequest(scenario, businessType, businessId, patientId, operatorStaffId,
                        input))
                .retrieve()
                .body(MAP_TYPE);
        Object data = body == null ? null : body.get("data");
        if (!(data instanceof Map<?, ?> dataMap)) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "ai-service returned empty result");
        }
        return AiSceneResponse.from(dataMap);
    }

    private Map<String, Object> triageInput(AiTriageRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("chiefComplaint", request.chiefComplaint());
        input.put("symptomDescription", request.symptomDescription());
        input.put("medicalHistory", request.medicalHistory());
        input.put("visitPurpose", request.visitPurpose());
        input.put("messages", request.messages());
        input.put("departments", request.departments());
        input.put("doctors", request.doctors());
        return input;
    }

    private String firstDepartmentName(AiTriageRequest request) {
        return request.departments().isEmpty() ? "全科门诊" : request.departments().get(0).name();
    }

    private CatalogDepartmentSnapshot chooseDepartment(AiTriageRequest request, String modelDepartmentName) {
        CatalogDepartmentSnapshot modelDepartment = request.departments().stream()
                .filter(department -> department.name() != null && department.name().equals(modelDepartmentName))
                .findFirst()
                .orElse(request.departments().isEmpty()
                        ? new CatalogDepartmentSnapshot(1L, "全科门诊", "全科门诊", "")
                        : request.departments().get(0));
        CatalogDepartmentSnapshot symptomDepartment = request.departments().stream()
                .max(Comparator.comparingInt(department -> triageKeywordScore(department, request)))
                .orElse(modelDepartment);
        int symptomScore = triageKeywordScore(symptomDepartment, request);
        int modelScore = triageKeywordScore(modelDepartment, request);
        boolean modelIsBroadInternalMedicine = "内科".equals(modelDepartment.name());
        if (symptomScore >= 20 && (modelIsBroadInternalMedicine || symptomScore > modelScore)) {
            return symptomDepartment;
        }
        return modelDepartment;
    }

    private int triageKeywordScore(CatalogDepartmentSnapshot department, AiTriageRequest request) {
        String symptomText = String.join(" ",
                textOrEmpty(request.chiefComplaint()),
                textOrEmpty(request.symptomDescription()),
                textOrEmpty(request.medicalHistory()),
                textOrEmpty(request.visitPurpose())).toLowerCase(java.util.Locale.ROOT);
        int score = 0;
        for (String keyword : textOrEmpty(department.triageKeywords()).split("[,，、;；\\s]+")) {
            String normalizedKeyword = keyword.trim().toLowerCase(java.util.Locale.ROOT);
            if (!normalizedKeyword.isBlank() && symptomText.contains(normalizedKeyword)) {
                score += 10;
            }
        }
        String departmentName = textOrEmpty(department.name());
        if (symptomText.contains("咳") || symptomText.contains("痰")
                || symptomText.contains("气短") || symptomText.contains("胸闷") || symptomText.contains("喘")) {
            if (departmentName.contains("呼吸")) {
                score += 30;
            } else if ("内科".equals(departmentName)) {
                score += 3;
            }
        }
        if ((symptomText.contains("胸痛") || symptomText.contains("心悸") || symptomText.contains("高血压"))
                && departmentName.contains("心血管")) {
            score += 30;
        }
        if ((symptomText.contains("腹痛") || symptomText.contains("腹泻")
                || symptomText.contains("反酸") || symptomText.contains("呕吐"))
                && departmentName.contains("消化")) {
            score += 30;
        }
        if ((symptomText.contains("儿童") || symptomText.contains("小儿")) && departmentName.contains("儿科")) {
            score += 30;
        }
        return score;
    }

    private List<RecommendedDoctorSnapshot> doctors(AiTriageRequest request, Long departmentId, String departmentName) {
        List<CatalogDoctorSnapshot> matched = request.doctors().stream()
                .filter(doctor -> doctor.departmentId() == null || doctor.departmentId().equals(departmentId)
                        || departmentName.equals(doctor.departmentName()))
                .sorted(Comparator.comparing(doctor -> Boolean.FALSE.equals(doctor.canRegister())))
                .limit(3)
                .toList();
        if (matched.isEmpty()) {
            matched = request.doctors().stream().limit(3).toList();
        }
        return matched.stream()
                .map(doctor -> new RecommendedDoctorSnapshot(doctor.doctorProfileId(), doctor.staffId(),
                        doctor.doctorName(), doctor.title(), doctor.specialty(),
                        doctor.registrationFee() == null ? BigDecimal.ZERO : doctor.registrationFee(),
                        doctor.canRegister()))
                .toList();
    }

    private TriageUrgency urgency(Map<String, Object> result) {
        String value = text(result, "urgency", "MEDIUM");
        try {
            return TriageUrgency.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return TriageUrgency.MEDIUM;
        }
    }

    private AiCallStatus status(AiSceneResponse response) {
        if ("DEGRADED".equalsIgnoreCase(response.status())) {
            return AiCallStatus.DEGRADED;
        }
        return AiCallStatus.SUCCEEDED;
    }

    private String degradedReason(AiSceneResponse response) {
        return "DEGRADED".equalsIgnoreCase(response.status()) ? String.join(",", response.warnings()) : null;
    }

    private String ragSummary(AiSceneResponse response) {
        return response.ragHit() ? "RAG_HIT" : "RAG_MISSED";
    }

    private String text(Map<String, Object> values, String key, String fallback) {
        Object value = values.get(key);
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private String textOrEmpty(String value) {
        return value == null ? "" : value;
    }

    private record AiSceneInvokeRequest(String scenario, String businessType, String businessId, Long patientId,
            Long operatorStaffId, Map<String, Object> input) {
    }

    private record AiSceneResponse(Long aiRecordId, String status, String promptVersion, boolean ragHit,
            Map<String, Object> result, List<String> warnings) {
        @SuppressWarnings("unchecked")
        static AiSceneResponse from(Map<?, ?> data) {
            return new AiSceneResponse(asLong(data.get("aiRecordId")), String.valueOf(data.get("status")),
                    (String) data.get("promptVersion"), Boolean.TRUE.equals(data.get("ragHit")),
                    data.get("result") instanceof Map<?, ?> result ? (Map<String, Object>) result : Map.of(),
                    data.get("warnings") instanceof List<?> warnings ? (List<String>) warnings : List.of());
        }

        private static Long asLong(Object value) {
            if (value instanceof Number number) {
                return number.longValue();
            }
            return value == null ? null : Long.valueOf(value.toString());
        }
    }
}

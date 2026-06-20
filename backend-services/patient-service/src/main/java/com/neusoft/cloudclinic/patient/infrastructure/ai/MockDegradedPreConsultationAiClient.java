package com.neusoft.cloudclinic.patient.infrastructure.ai;

import com.neusoft.cloudclinic.patient.domain.AiCallStatus;
import com.neusoft.cloudclinic.patient.domain.TriageUrgency;
import com.neusoft.cloudclinic.patient.dto.PreConsultationMessageResponse;
import com.neusoft.cloudclinic.patient.dto.RecommendedDoctorSnapshot;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
@ConditionalOnMissingBean(PreConsultationAiClient.class)
public class MockDegradedPreConsultationAiClient implements PreConsultationAiClient {

    @Override
    public AiFollowUpResponse askFollowUp(AiFollowUpRequest request) {
        return new AiFollowUpResponse("请补充症状持续时间和是否发热。",
                "mock-summary-" + request.sessionId(), "mock-ai-" + request.sessionId(),
                "mock-rag-hit", "patient-preconsultation-mock-v1", AiCallStatus.DEGRADED, "mock-degraded");
    }

    @Override
    public AiTriageResponse triage(AiTriageRequest request) {
        TriageUrgency urgency = inferUrgency(request.chiefComplaint(), request.symptomDescription());
        return new AiTriageResponse(1L, "全科门诊",
                List.of(new RecommendedDoctorSnapshot(1001L, 2001L, "张医生", "主治医师", "全科",
                        BigDecimal.valueOf(20), Boolean.TRUE)),
                "mock-triage", urgency, "普通门诊", "mock-triage-summary", "mock-ai-" + request.sessionId(),
                "mock-rag-hit", "patient-preconsultation-mock-v1", AiCallStatus.DEGRADED, "mock-degraded");
    }

    private TriageUrgency inferUrgency(String chiefComplaint, String symptomDescription) {
        String text = ((chiefComplaint == null ? "" : chiefComplaint) + " " + (symptomDescription == null ? "" : symptomDescription)).toLowerCase();
        if (text.contains("胸痛") || text.contains("昏迷") || text.contains("呼吸困难")) {
            return TriageUrgency.EMERGENCY;
        }
        if (text.contains("高热") || text.contains("剧痛")) {
            return TriageUrgency.HIGH;
        }
        if (text.contains("发热") || text.contains("咳嗽")) {
            return TriageUrgency.MEDIUM;
        }
        return TriageUrgency.LOW;
    }
}

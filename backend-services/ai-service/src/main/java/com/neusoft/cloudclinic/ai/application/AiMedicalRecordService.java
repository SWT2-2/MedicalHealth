package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiMedicalRecordService extends AbstractScenarioAiService {
    public AiMedicalRecordService(AiApplicationService aiApplicationService) {
        super(aiApplicationService);
    }

    public AiSceneResponse generateDraft(Long visitCaseId, Long patientId, Long doctorStaffId,
            Map<String, Object> input) {
        return invoke(AiScenario.MEDICAL_RECORD_DRAFT, "VISIT", String.valueOf(visitCaseId), patientId,
                doctorStaffId, input);
    }
}

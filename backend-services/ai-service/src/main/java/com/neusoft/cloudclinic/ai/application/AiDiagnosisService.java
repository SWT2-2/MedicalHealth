package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiDiagnosisService extends AbstractScenarioAiService {
    public AiDiagnosisService(AiApplicationService aiApplicationService) {
        super(aiApplicationService);
    }

    public AiSceneResponse suggest(Long visitCaseId, Long patientId, Long doctorStaffId, Map<String, Object> input) {
        return invoke(AiScenario.DIAGNOSTIC_ASSIST, "VISIT", String.valueOf(visitCaseId), patientId,
                doctorStaffId, input);
    }
}

package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiTriageService extends AbstractScenarioAiService {
    public AiTriageService(AiApplicationService aiApplicationService) {
        super(aiApplicationService);
    }

    public AiSceneResponse consult(String sessionId, Long patientId, Map<String, Object> input) {
        return invoke(AiScenario.TRIAGE, "PRE_CONSULTATION", sessionId, patientId, null, input);
    }
}

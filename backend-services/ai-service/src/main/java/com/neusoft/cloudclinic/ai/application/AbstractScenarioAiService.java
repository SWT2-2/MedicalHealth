package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneRequest;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import java.util.UUID;

abstract class AbstractScenarioAiService {

    private final AiApplicationService aiApplicationService;

    protected AbstractScenarioAiService(AiApplicationService aiApplicationService) {
        this.aiApplicationService = aiApplicationService;
    }

    protected AiSceneResponse invoke(AiScenario scenario, String businessType, String businessId,
            Long patientId, Long operatorStaffId, Map<String, Object> input) {
        return aiApplicationService.invoke(new AiSceneRequest(scenario, businessType, businessId, patientId,
                operatorStaffId, input, false), scenario.name() + "-" + UUID.randomUUID());
    }
}

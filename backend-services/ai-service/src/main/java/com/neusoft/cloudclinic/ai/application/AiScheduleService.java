package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiScheduleService extends AbstractScenarioAiService {
    public AiScheduleService(AiApplicationService aiApplicationService) {
        super(aiApplicationService);
    }

    public AiSceneResponse suggest(Long departmentId, Long operatorStaffId, Map<String, Object> input) {
        return invoke(AiScenario.SCHEDULE_SUGGESTION, "SCHEDULE", String.valueOf(departmentId), null,
                operatorStaffId, input);
    }
}

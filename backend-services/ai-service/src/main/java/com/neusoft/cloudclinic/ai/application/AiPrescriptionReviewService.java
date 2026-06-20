package com.neusoft.cloudclinic.ai.application;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiSceneResponse;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiPrescriptionReviewService extends AbstractScenarioAiService {
    public AiPrescriptionReviewService(AiApplicationService aiApplicationService) {
        super(aiApplicationService);
    }

    public AiSceneResponse review(Long prescriptionId, Long patientId, Long doctorStaffId, Map<String, Object> input) {
        return invoke(AiScenario.PRESCRIPTION_REVIEW, "PRESCRIPTION", String.valueOf(prescriptionId), patientId,
                doctorStaffId, input);
    }
}

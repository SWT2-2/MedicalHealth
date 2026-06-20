package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import java.time.LocalDateTime;

public record AiRecordSummaryResponse(
        Long aiRecordId,
        String aiRecordNo,
        AiScenario scene,
        String businessObjectType,
        String businessObjectId,
        String promptVersion,
        AiCallMode mode,
        AiCallStatus status,
        boolean ragHit,
        LocalDateTime completedAt
) {
}

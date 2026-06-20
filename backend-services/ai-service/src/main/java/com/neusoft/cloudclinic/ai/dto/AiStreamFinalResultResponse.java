package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.AiStreamStatus;
import java.util.Map;

public record AiStreamFinalResultResponse(
        Long aiRecordId,
        String aiRecordNo,
        Long streamSessionId,
        String streamSessionNo,
        AiScenario scene,
        AiStreamStatus status,
        Integer finalVersion,
        String finalText,
        Map<String, Object> finalResult,
        String checksum
) {
}

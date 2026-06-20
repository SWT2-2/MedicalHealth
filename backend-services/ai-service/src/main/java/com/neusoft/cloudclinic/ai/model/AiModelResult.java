package com.neusoft.cloudclinic.ai.model;

import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import java.util.List;
import java.util.Map;

public record AiModelResult(
        Map<String, Object> result,
        List<String> warnings,
        Map<String, Object> metadata,
        AiCallMode mode,
        AiCallStatus status
) {
}

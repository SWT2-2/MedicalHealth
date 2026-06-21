package com.neusoft.cloudclinic.ai.model;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import java.util.Map;

public record AiModelRequest(
        AiScenario scenario,
        String promptTemplate,
        String promptVersion,
        Map<String, Object> input,
        Map<String, Object> ragContext,
        boolean degraded
) {
    public AiModelRequest {
        input = input == null ? Map.of() : input;
        ragContext = ragContext == null ? Map.of() : ragContext;
    }
}

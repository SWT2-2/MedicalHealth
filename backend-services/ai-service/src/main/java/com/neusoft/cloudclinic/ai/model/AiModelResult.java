package com.neusoft.cloudclinic.ai.model;

import java.util.List;
import java.util.Map;

public record AiModelResult(
        Map<String, Object> result,
        List<String> warnings,
        Map<String, Object> metadata
) {
}

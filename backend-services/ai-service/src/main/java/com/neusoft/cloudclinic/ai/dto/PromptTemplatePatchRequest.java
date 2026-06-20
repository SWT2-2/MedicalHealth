package com.neusoft.cloudclinic.ai.dto;

import java.util.List;
import java.util.Map;

public record PromptTemplatePatchRequest(
        String name,
        List<String> variables,
        Map<String, Object> outputSchema,
        List<String> safetyRules,
        String content,
        String editNote,
        String baseVersion
) {
}

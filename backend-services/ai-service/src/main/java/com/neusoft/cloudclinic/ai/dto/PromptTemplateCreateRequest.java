package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;

public record PromptTemplateCreateRequest(
        @NotNull AiScenario scene,
        @NotBlank String name,
        List<String> variables,
        Map<String, Object> outputSchema,
        List<String> safetyRules,
        @NotBlank String content,
        String versionNote
) {
}

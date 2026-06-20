package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotBlank;

public record PromptTemplateRollbackRequest(
        @NotBlank String targetVersion,
        String reason
) {
}

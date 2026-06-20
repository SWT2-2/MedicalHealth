package com.neusoft.cloudclinic.ai.dto;

public record PromptTemplateDisableRequest(
        String version,
        String reason,
        Long replacementTemplateId
) {
}

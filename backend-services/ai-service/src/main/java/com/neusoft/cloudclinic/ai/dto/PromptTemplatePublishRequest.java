package com.neusoft.cloudclinic.ai.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;

public record PromptTemplatePublishRequest(
        @NotBlank String version,
        List<Long> validationSampleIds,
        String publishNote,
        String publishedBy
) {
}

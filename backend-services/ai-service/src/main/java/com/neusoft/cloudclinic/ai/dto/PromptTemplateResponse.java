package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import java.time.LocalDateTime;

public record PromptTemplateResponse(
        Long id,
        AiScenario scenario,
        String templateVersion,
        String title,
        boolean active,
        PromptTemplateStatus status,
        String activeVersion,
        String latestVersion,
        String owner,
        LocalDateTime updatedAt,
        String versionNote
) {
}

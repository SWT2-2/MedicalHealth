package com.neusoft.cloudclinic.ai.dto;

import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record PromptTemplateVersionResponse(
        Long id,
        String version,
        PromptTemplateStatus status,
        String title,
        List<String> variables,
        Map<String, Object> outputSchema,
        List<String> safetyRules,
        String content,
        String versionNote,
        Map<String, Object> validationReport,
        String publishedBy,
        LocalDateTime publishedAt,
        LocalDateTime disabledAt,
        String rollbackFrom
) {
}

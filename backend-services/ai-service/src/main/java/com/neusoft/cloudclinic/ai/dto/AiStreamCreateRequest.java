package com.neusoft.cloudclinic.ai.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiStreamCreateRequest(
        @NotNull @JsonAlias("scene") AiScenario scenario,
        @JsonAlias("businessObjectType") String businessType,
        @JsonAlias("businessObjectId") String businessId,
        Long patientId,
        Long operatorStaffId,
        @JsonAlias({"inlineInput", "inputRef"}) Map<String, Object> input,
        String streamMode,
        Boolean ragEnabled,
        String promptVersion,
        String clientRequestId
) {
}

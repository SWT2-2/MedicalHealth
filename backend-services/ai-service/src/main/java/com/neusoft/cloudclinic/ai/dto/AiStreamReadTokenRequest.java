package com.neusoft.cloudclinic.ai.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.neusoft.cloudclinic.ai.domain.AiScenario;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiStreamReadTokenRequest(
        @JsonAlias("scene") AiScenario scenario,
        @JsonAlias("businessObjectType") String businessType,
        @JsonAlias("businessObjectId") String businessId,
        String reason,
        Integer lastKnownSequence
) {
}

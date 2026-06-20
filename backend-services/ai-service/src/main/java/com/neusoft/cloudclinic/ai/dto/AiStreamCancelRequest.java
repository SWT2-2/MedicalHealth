package com.neusoft.cloudclinic.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiStreamCancelRequest(
        String reason,
        Integer lastReceivedSequence
) {
}

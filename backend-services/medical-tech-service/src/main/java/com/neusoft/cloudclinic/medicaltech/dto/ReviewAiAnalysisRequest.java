package com.neusoft.cloudclinic.medicaltech.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ReviewAiAnalysisRequest(
        @NotNull Action action,
        String modifiedFindingText,
        String modifiedOverlayJson,
        @NotBlank String reviewComment,
        Long version) {

    public enum Action {
        ADOPT,
        MODIFY,
        REJECT
    }
}

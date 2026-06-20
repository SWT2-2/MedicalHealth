package com.neusoft.cloudclinic.medicaltech.dto;

import jakarta.validation.constraints.NotNull;

public record ReviewAiReportRequest(Boolean approved, Action action, String modifiedReportContent,
        String reviewComment, Long version) {

    public enum Action {
        ADOPT,
        MODIFY,
        REJECT
    }

    @NotNull
    public Action resolvedAction() {
        if (action != null) {
            return action;
        }
        return Boolean.TRUE.equals(approved) ? Action.ADOPT : Action.REJECT;
    }
}

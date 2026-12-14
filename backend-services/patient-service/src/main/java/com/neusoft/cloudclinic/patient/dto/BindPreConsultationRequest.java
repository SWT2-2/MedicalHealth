package com.neusoft.cloudclinic.patient.dto;

import jakarta.validation.constraints.NotNull;

public record BindPreConsultationRequest(@NotNull Long sessionId, Long registrationId, Long visitCaseId,
        Long patientId) {
}

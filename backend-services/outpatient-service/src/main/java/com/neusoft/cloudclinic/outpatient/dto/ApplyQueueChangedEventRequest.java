package com.neusoft.cloudclinic.outpatient.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ApplyQueueChangedEventRequest(
        @NotBlank String eventId,
        @NotNull Long registrationId,
        @NotNull Long queueTicketId,
        @NotBlank String status,
        String reason,
        String traceId) {
}

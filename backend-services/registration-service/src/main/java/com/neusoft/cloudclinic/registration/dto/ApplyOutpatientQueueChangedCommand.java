package com.neusoft.cloudclinic.registration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ApplyOutpatientQueueChangedCommand(
        @NotBlank String eventId,
        @NotNull Long registrationId,
        @NotNull Long queueTicketId,
        @NotBlank String status,
        String reason,
        String traceId) {
}

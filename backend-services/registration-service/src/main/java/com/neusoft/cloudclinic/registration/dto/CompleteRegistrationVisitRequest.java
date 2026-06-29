package com.neusoft.cloudclinic.registration.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record CompleteRegistrationVisitRequest(
        String eventId,
        @NotNull Long registrationId,
        Long visitCaseId,
        Long medicalRecordId,
        Long archiveId,
        String archiveNo,
        LocalDateTime archivedAt,
        String traceId) {
}

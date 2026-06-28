package com.neusoft.cloudclinic.outpatient.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record ApplyCaseArchivedEventRequest(
        @NotNull Long visitCaseId,
        @NotNull Long medicalRecordId,
        @NotNull Long archiveId,
        @NotBlank String archiveNo,
        LocalDateTime archivedAt,
        String eventId,
        String traceId) {
}

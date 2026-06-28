package com.neusoft.cloudclinic.medicalrecord.dto;

import java.time.LocalDateTime;

public record ApplyCaseArchivedEventRequest(
        Long visitCaseId,
        Long medicalRecordId,
        Long archiveId,
        String archiveNo,
        LocalDateTime archivedAt,
        String eventId,
        String traceId) {
}

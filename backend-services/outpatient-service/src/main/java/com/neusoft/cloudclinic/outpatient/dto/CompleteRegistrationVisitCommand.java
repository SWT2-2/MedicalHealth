package com.neusoft.cloudclinic.outpatient.dto;

import java.time.LocalDateTime;

public record CompleteRegistrationVisitCommand(
        String eventId,
        Long registrationId,
        Long visitCaseId,
        Long medicalRecordId,
        Long archiveId,
        String archiveNo,
        LocalDateTime archivedAt,
        String traceId) {
}

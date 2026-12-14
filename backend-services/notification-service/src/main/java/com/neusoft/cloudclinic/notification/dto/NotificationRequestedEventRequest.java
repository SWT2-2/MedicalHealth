package com.neusoft.cloudclinic.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NotificationRequestedEventRequest(
        @Size(max = 64) String sourceEventId,
        @Size(max = 128) String sourceEventType,
        @Size(max = 64) String sourceCommandId,
        @Size(max = 128) String sourceActionId,
        @NotBlank @Size(max = 64) String sourceService,
        @Size(max = 64) String notificationType,
        Long recipientAccountId,
        Long recipientPatientId,
        Long recipientStaffId,
        @Size(max = 64) String recipientRole,
        Long recipientDepartmentId,
        Long visitCaseId,
        @NotBlank @Size(max = 128) String title,
        @NotBlank @Size(max = 1024) String content,
        @NotBlank @Size(max = 32) String severity,
        @Size(max = 64) String businessType,
        @Size(max = 64) String businessId,
        @Size(max = 128) String deduplicationKey) {
}

package com.neusoft.cloudclinic.common.notification;

public record NotificationRequestedEventRequest(
        String sourceEventId,
        String sourceEventType,
        String sourceCommandId,
        String sourceActionId,
        String sourceService,
        String notificationType,
        Long recipientAccountId,
        Long recipientPatientId,
        Long recipientStaffId,
        String recipientRole,
        Long recipientDepartmentId,
        Long visitCaseId,
        String title,
        String content,
        String severity,
        String businessType,
        String businessId,
        String deduplicationKey) {
}

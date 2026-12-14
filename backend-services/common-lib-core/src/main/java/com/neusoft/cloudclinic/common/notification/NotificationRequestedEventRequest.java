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

    /**
     * Backward-compatible constructor without {@code recipientStaffId}, kept only so that intermediate
     * commits in this split series keep compiling. Removed once every caller passes the staff target.
     */
    public NotificationRequestedEventRequest(
            String sourceEventId,
            String sourceEventType,
            String sourceCommandId,
            String sourceActionId,
            String sourceService,
            String notificationType,
            Long recipientAccountId,
            Long recipientPatientId,
            String recipientRole,
            Long recipientDepartmentId,
            Long visitCaseId,
            String title,
            String content,
            String severity,
            String businessType,
            String businessId,
            String deduplicationKey) {
        this(sourceEventId, sourceEventType, sourceCommandId, sourceActionId, sourceService,
                notificationType, recipientAccountId, recipientPatientId, null, recipientRole,
                recipientDepartmentId, visitCaseId, title, content, severity, businessType,
                businessId, deduplicationKey);
    }
}

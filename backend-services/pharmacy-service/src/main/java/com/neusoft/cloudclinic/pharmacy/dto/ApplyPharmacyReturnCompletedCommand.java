package com.neusoft.cloudclinic.pharmacy.dto;

import java.time.LocalDateTime;

public record ApplyPharmacyReturnCompletedCommand(
        String eventId,
        Long prescriptionId,
        Long patientId,
        Long chargeBillId,
        Long returnRecordId,
        Long refundRecordId,
        Long paymentRecordId,
        LocalDateTime completedAt,
        String sourceEventId,
        String traceId) {
}

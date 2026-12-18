package com.neusoft.cloudclinic.prescription.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record ApplyPharmacyReturnCompletedEventRequest(
        @NotBlank String eventId,
        @NotNull Long prescriptionId,
        @NotNull Long patientId,
        @NotNull Long chargeBillId,
        @NotNull Long returnRecordId,
        Long refundRecordId,
        Long paymentRecordId,
        LocalDateTime completedAt,
        String sourceEventId,
        String traceId) {
}

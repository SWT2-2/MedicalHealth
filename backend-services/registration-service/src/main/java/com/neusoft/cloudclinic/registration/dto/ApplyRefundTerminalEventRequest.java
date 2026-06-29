package com.neusoft.cloudclinic.registration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record ApplyRefundTerminalEventRequest(
        @NotBlank String eventId,
        @NotBlank String eventType,
        @NotNull Long refundId,
        @NotNull Long chargeBillId,
        Long paymentRecordId,
        @NotBlank String businessType,
        @NotNull Long businessId,
        @NotNull Long patientId,
        BigDecimal amount,
        String status,
        String sourceService,
        String sourceEventId,
        String traceId) {
}

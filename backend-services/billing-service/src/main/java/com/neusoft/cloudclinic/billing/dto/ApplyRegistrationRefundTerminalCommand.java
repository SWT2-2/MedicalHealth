package com.neusoft.cloudclinic.billing.dto;

import java.math.BigDecimal;

public record ApplyRegistrationRefundTerminalCommand(
        String eventId,
        String eventType,
        Long refundId,
        Long chargeBillId,
        Long paymentRecordId,
        String businessType,
        Long businessId,
        Long patientId,
        BigDecimal amount,
        String status,
        String sourceService,
        String sourceEventId,
        String traceId) {
}

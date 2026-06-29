package com.neusoft.cloudclinic.registration.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record RefundResponse(
        Long id,
        String refundNo,
        Long chargeBillId,
        Long paymentRecordId,
        String businessType,
        Long businessId,
        Long patientId,
        BigDecimal amount,
        String status,
        String reason,
        String rejectReason,
        String manualCloseReason,
        Boolean allowArchive,
        LocalDateTime appliedAt,
        LocalDateTime processedAt,
        LocalDateTime closedAt,
        Long version) {
}

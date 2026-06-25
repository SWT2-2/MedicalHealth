package com.neusoft.cloudclinic.billing.dto;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ChargeBillResponse(
        Long id,
        String billNo,
        BillingBusinessType businessType,
        Long businessId,
        Long patientId,
        BigDecimal totalAmount,
        BigDecimal paidAmount,
        BigDecimal refundedAmount,
        ChargeBillStatus status,
        LocalDateTime paidAt,
        LocalDateTime createdAt,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long itemId,
        String itemName,
        Long doctorStaffId,
        Long doctorProfileId,
        Long departmentId,
        String departmentName,
        Long version
) {
    public ChargeBillResponse(Long id, String billNo, BillingBusinessType businessType, Long businessId,
            Long patientId, BigDecimal totalAmount, BigDecimal paidAmount, ChargeBillStatus status,
            LocalDateTime paidAt, Long version) {
        this(id, billNo, businessType, businessId, patientId, totalAmount, paidAmount, BigDecimal.ZERO, status,
                paidAt, null, null, null, null, null, null, null, null, null, null, version);
    }
}

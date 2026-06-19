package com.neusoft.cloudclinic.prescription.dto;

import java.math.BigDecimal;

public record CreateChargeBillCommand(
        String businessType,
        Long businessId,
        Long patientId,
        BigDecimal amount,
        String itemName,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long itemId,
        Long doctorStaffId,
        Long doctorProfileId,
        Long departmentId,
        String departmentName,
        String idempotencyKey) {
}

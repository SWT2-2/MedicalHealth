package com.neusoft.cloudclinic.billing.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateChargeBillRequest(
        @NotBlank String businessType,
        @NotNull Long businessId,
        @NotNull Long patientId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 256) String itemName,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long itemId,
        Long doctorStaffId,
        Long doctorProfileId,
        Long departmentId,
        String departmentName,
        String idempotencyKey
) {
}

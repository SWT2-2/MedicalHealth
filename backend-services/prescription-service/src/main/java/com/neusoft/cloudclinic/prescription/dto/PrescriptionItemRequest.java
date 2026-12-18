package com.neusoft.cloudclinic.prescription.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record PrescriptionItemRequest(
        Long drugId,
        @NotBlank String drugName,
        String dosage,
        String usageMethod,
        String frequency,
        @Min(1) Integer durationDays,
        @NotNull @Min(1) Integer quantity,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
        String remarks) {
}

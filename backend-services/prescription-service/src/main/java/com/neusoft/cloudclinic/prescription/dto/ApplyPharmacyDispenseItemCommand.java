package com.neusoft.cloudclinic.prescription.dto;

import java.math.BigDecimal;

public record ApplyPharmacyDispenseItemCommand(Long drugId, String drugName, String dosage,
        String usageMethod, String frequency, Integer durationDays, Integer quantity,
        BigDecimal unitPrice, BigDecimal amount, String remarks) {
}

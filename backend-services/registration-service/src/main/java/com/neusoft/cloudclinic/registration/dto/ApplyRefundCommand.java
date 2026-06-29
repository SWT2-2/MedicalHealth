package com.neusoft.cloudclinic.registration.dto;

import java.math.BigDecimal;

public record ApplyRefundCommand(
        BigDecimal amount,
        String reason,
        String operatorId,
        String businessType,
        Long businessId) {
}

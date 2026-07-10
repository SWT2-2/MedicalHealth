package com.neusoft.cloudclinic.kingbase.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateRegistrationStatusRequest(
        @NotBlank String status,
        @NotBlank String paymentStatus,
        String remark
) {
}


package com.neusoft.cloudclinic.pharmacy.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PharmacyInventoryRequest(@NotNull Long drugId, @NotBlank String drugName,
        @Min(0) Integer stockQuantity, @Min(0) Integer lockedQuantity, String unit,
        Boolean autoDispenseEnabled, String status) {
}

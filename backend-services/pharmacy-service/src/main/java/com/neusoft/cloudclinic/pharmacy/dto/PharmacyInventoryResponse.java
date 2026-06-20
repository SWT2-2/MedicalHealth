package com.neusoft.cloudclinic.pharmacy.dto;

public record PharmacyInventoryResponse(Long id, Long drugId, String drugName, Integer stockQuantity,
        Integer lockedQuantity, Integer availableQuantity, String unit, Boolean autoDispenseEnabled, String status,
        Long version) {
}

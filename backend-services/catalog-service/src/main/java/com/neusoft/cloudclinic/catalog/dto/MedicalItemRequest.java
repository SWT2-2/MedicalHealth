package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record MedicalItemRequest(@NotBlank String itemCode, @NotBlank String name,
        @NotNull MedicalItemType itemType, BigDecimal price, Long executionDepartmentId,
        String executionDepartmentName, String sampleRequirement, String bodyPart, String treatmentInstruction,
        CatalogStatus status) {
}

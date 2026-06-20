package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

public record MedicineCatalogRequest(@NotBlank String medicineCode, @NotBlank String genericName, String tradeName,
        String specification, String dosageForm, String unit, BigDecimal price, String stockUnit,
        CatalogStatus status) {
}

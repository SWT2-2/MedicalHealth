package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.TemplateScope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

public record PrescriptionTemplateRequest(@NotBlank String templateCode, @NotBlank String name,
        @NotNull TemplateScope scope, Long departmentId, Long doctorProfileId, String description,
        CatalogStatus status, @Valid List<Item> items) {

    public record Item(Long medicineId, String medicineCode, @NotBlank String medicineName, String specification,
            String dosageForm, BigDecimal unitPrice, BigDecimal quantity, String unit, String dosage,
            String frequency, String usageMethod, Integer days, Integer sortOrder) {
    }
}

package com.neusoft.cloudclinic.outpatient.dto;

import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ConfirmMedicalOrderRequest(@NotNull MedicalOrderType orderType, Long itemId,
        @NotBlank String itemName, @NotNull @Min(1) Integer quantity, String instructions,
        Long aiSuggestionDraftId, String doctorReviewConclusion) {
}

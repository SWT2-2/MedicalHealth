package com.neusoft.cloudclinic.outpatient.dto;

import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;

public record MedicalOrderResponse(Long id, Long visitCaseId, MedicalOrderType orderType,
        Long itemId, String itemName, Integer quantity, String instructions,
        Long confirmedByStaffId, Long chargeBillId, Long version) {
}

package com.neusoft.cloudclinic.pharmacy.dto;

import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DispenseOrderResponse(Long id, String dispenseNo, DispenseStatus status,
        PharmacyReturnStatus returnStatus,
        Long prescriptionId, String prescriptionNo, Long medicalOrderId, Long visitCaseId,
        Long registrationId, Long patientId, Long doctorStaffId, Long departmentId,
        String patientName,
        Long chargeBillId, Long paymentRecordId, BigDecimal paidAmount, LocalDateTime paidAt,
        Long preparedByStaffId, LocalDateTime preparedAt, Long dispensedByStaffId,
        LocalDateTime dispensedAt, String remarks, Long version, List<DispenseItemResponse> items) {
}

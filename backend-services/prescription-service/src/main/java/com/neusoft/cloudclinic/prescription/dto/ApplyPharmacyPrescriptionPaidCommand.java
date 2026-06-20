package com.neusoft.cloudclinic.prescription.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ApplyPharmacyPrescriptionPaidCommand(
        String eventId,
        Long prescriptionId,
        String prescriptionNo,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long patientId,
        Long doctorStaffId,
        Long departmentId,
        Long chargeBillId,
        Long paymentRecordId,
        BigDecimal paidAmount,
        LocalDateTime paidAt,
        List<ApplyPharmacyDispenseItemCommand> items,
        String traceId) {
}

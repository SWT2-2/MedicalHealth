package com.neusoft.cloudclinic.prescription.dto;

import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PrescriptionResponse(Long id, String prescriptionNo, PrescriptionStatus status,
        Long medicalOrderId, Long visitCaseId, Long registrationId, Long patientId,
        Long doctorStaffId, Long departmentId, String diagnosisSummary, Long templateId,
        BigDecimal totalAmount, Long confirmedAiReviewId, String manualOverrideReason, String approvalReference,
        Long chargeBillId, String withdrawReason, String compensationStatus, String compensationAction,
        String compensationContext, Integer compensationRetryCount, LocalDateTime nextCompensationRetryAt,
        LocalDateTime confirmedAt, LocalDateTime withdrawnAt, LocalDateTime paidAt,
        Long version, List<PrescriptionItemResponse> items, PrescriptionPaymentResponse payment,
        PrescriptionAiReviewResponse aiReview) {
}

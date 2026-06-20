package com.neusoft.cloudclinic.medicalrecord.dto;

import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordStatus;
import java.time.LocalDateTime;

public record MedicalRecordResponse(
        Long id,
        String recordNo,
        Long draftId,
        Long visitCaseId,
        Long patientId,
        String patientName,
        Long doctorStaffId,
        Long departmentId,
        MedicalRecordStatus status,
        String chiefComplaint,
        String presentIllness,
        String pastHistory,
        String physicalExam,
        String auxiliaryExamSummary,
        String treatmentSummary,
        String diagnosis,
        String treatmentAdvice,
        Long confirmedByStaffId,
        LocalDateTime confirmedAt,
        Long version) {
}

package com.neusoft.cloudclinic.medicaltech.dto;

import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import java.time.LocalDateTime;

public record MedicalTechTaskResponse(
        Long id,
        String taskNo,
        MedicalTechTaskType taskType,
        MedicalTechTaskStatus status,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long patientId,
        String patientName,
        Long doctorStaffId,
        Long doctorProfileId,
        Long departmentId,
        String departmentName,
        Long chargeBillId,
        Long paymentRecordId,
        Long itemId,
        String itemName,
        LocalDateTime sampleCollectedAt,
        LocalDateTime acceptedAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        String executionSummary,
        Long version,
        FinalResultResponse finalResult) {
}

package com.neusoft.cloudclinic.treatment.dto;

import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import java.time.LocalDateTime;

public record TreatmentTaskResponse(
        Long id,
        String taskNo,
        TreatmentTaskType taskType,
        TreatmentTaskStatus status,
        Long medicalOrderId,
        Long visitCaseId,
        Long registrationId,
        Long patientId,
        String patientName,
        Long chargeBillId,
        Long paymentRecordId,
        Long itemId,
        String itemName,
        LocalDateTime acceptedAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        String executionSummary,
        Long version) {
}

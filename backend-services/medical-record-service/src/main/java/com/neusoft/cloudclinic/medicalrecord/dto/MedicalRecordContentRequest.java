package com.neusoft.cloudclinic.medicalrecord.dto;

import jakarta.validation.constraints.Size;

public record MedicalRecordContentRequest(
        @Size(max = 2000) String chiefComplaint,
        String presentIllness,
        String pastHistory,
        String physicalExam,
        String auxiliaryExamSummary,
        String treatmentSummary,
        String diagnosis,
        String treatmentAdvice) {
}

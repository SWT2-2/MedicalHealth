package com.neusoft.cloudclinic.medicalrecord.dto;

import jakarta.validation.constraints.Size;

/**
 * Unsaved draft preview payload. Every clinical field is optional and bounded so dirty input can
 * never be used to build an unbounded graph.
 */
public record ClinicalGraphPreviewRequest(
        @Size(max = 8000) String chiefComplaint,
        @Size(max = 8000) String presentIllness,
        @Size(max = 8000) String pastHistory,
        @Size(max = 8000) String physicalExam,
        @Size(max = 8000) String auxiliaryExamSummary,
        @Size(max = 8000) String treatmentSummary,
        @Size(max = 8000) String diagnosis,
        @Size(max = 8000) String treatmentAdvice) {
}

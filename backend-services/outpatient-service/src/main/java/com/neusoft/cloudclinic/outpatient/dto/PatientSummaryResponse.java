package com.neusoft.cloudclinic.outpatient.dto;

import java.time.LocalDateTime;

public record PatientSummaryResponse(Long patientId, String patientName, Long preConsultationSessionId,
        String preConsultationChiefComplaint, String preConsultationSymptomDescription,
        String preConsultationMedicalHistory, String preConsultationSummary, String preConsultationTriageSummary,
        String preConsultationRagHitSummary, String preConsultationUrgency, LocalDateTime preConsultationUpdatedAt) {

    public PatientSummaryResponse(Long patientId, String patientName) {
        this(patientId, patientName, null, null, null, null, null, null, null, null, null);
    }
}

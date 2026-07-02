package com.neusoft.cloudclinic.patient.dto;

import com.neusoft.cloudclinic.patient.domain.TriageUrgency;

import java.time.LocalDateTime;

public record InternalDoctorInitialSummaryResponse(Long sessionId, Long patientId, String patientName,
        String chiefComplaint, String symptomDescription, String medicalHistory, String conversationSummary,
        String triageSummary, String ragHitSummary, TriageUrgency urgency, LocalDateTime updatedAt) {
}

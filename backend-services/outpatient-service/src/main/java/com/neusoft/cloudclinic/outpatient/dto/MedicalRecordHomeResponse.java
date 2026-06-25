package com.neusoft.cloudclinic.outpatient.dto;

import java.util.List;

public record MedicalRecordHomeResponse(VisitCaseResponse visitCase, PatientSummaryResponse patientSummary,
        InitialConsultationResponse initialConsultation, List<DiagnosisResponse> diagnoses,
        List<MedicalOrderResponse> medicalOrders, List<AiSuggestionDraftResponse> aiSuggestions,
        MedicalRecordHomeStatusResponse workflowStatus) {
}

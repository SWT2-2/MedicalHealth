package com.neusoft.cloudclinic.patient.dto;

public record InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone,
        String allergyHistory, String pastMedicalHistory) {

    public InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone) {
        this(patientId, patientNo, realName, phone, null, null);
    }
}

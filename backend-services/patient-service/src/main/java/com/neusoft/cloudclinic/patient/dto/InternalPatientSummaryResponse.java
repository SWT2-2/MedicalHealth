package com.neusoft.cloudclinic.patient.dto;

public record InternalPatientSummaryResponse(Long patientId, String patientNo, String realName, String phone) {
}

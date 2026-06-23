package com.neusoft.cloudclinic.auth.dto;

public record InternalPatientAccountCreateResponse(
        Long accountId,
        String authUsername,
        Long patientId,
        String activeRole,
        String tenant) {
}

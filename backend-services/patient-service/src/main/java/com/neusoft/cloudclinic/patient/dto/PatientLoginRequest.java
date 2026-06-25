package com.neusoft.cloudclinic.patient.dto;

import jakarta.validation.constraints.NotBlank;

public record PatientLoginRequest(@NotBlank String username, @NotBlank String password, String captchaId,
        String captcha, String tenant) {

    public PatientLoginRequest(String username, String password) {
        this(username, password, null, null, null);
    }
}

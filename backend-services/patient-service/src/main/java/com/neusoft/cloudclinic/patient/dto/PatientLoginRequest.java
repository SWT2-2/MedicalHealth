package com.neusoft.cloudclinic.patient.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PatientLoginRequest(
        @NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "请输入有效的患者手机号") String username,
        @NotBlank String password, String captchaId,
        String captcha, String tenant) {

    public PatientLoginRequest(String username, String password) {
        this(username, password, null, null, null);
    }
}

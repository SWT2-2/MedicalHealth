package com.neusoft.cloudclinic.auth.dto;

import jakarta.validation.constraints.NotBlank;

public class InternalPatientLoginRequest {

    @NotBlank
    private String authUsername;
    @NotBlank
    private String password;
    private Long patientId;
    private String traceId;
    private String captchaId;
    private String captcha;

    public String getAuthUsername() { return authUsername; }
    public void setAuthUsername(String authUsername) { this.authUsername = authUsername; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getCaptchaId() { return captchaId; }
    public void setCaptchaId(String captchaId) { this.captchaId = captchaId; }
    public String getCaptcha() { return captcha; }
    public void setCaptcha(String captcha) { this.captcha = captcha; }
}

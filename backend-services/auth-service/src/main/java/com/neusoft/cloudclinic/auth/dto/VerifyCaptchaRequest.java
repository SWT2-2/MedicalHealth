package com.neusoft.cloudclinic.auth.dto;

import jakarta.validation.constraints.NotBlank;

public class VerifyCaptchaRequest {

    @NotBlank
    private String captchaId;
    @NotBlank
    private String captcha;

    public String getCaptchaId() {
        return captchaId;
    }

    public void setCaptchaId(String captchaId) {
        this.captchaId = captchaId;
    }

    public String getCaptcha() {
        return captcha;
    }

    public void setCaptcha(String captcha) {
        this.captcha = captcha;
    }
}

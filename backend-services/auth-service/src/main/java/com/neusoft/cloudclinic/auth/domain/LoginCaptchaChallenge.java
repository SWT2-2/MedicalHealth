package com.neusoft.cloudclinic.auth.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

@Entity
@Table(name = "login_captcha_challenge", uniqueConstraints = {
        @UniqueConstraint(name = "uk_login_captcha_challenge_captcha_id", columnNames = "captcha_id")
}, indexes = {
        @Index(name = "idx_login_captcha_challenge_expires_at", columnList = "expires_at")
})
public class LoginCaptchaChallenge extends BaseEntity {

    @Column(name = "captcha_id", nullable = false, length = 64)
    private String captchaId;

    @Column(name = "captcha_code_hash", nullable = false, length = 128)
    private String captchaCodeHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    public String getCaptchaId() {
        return captchaId;
    }

    public void setCaptchaId(String captchaId) {
        this.captchaId = captchaId;
    }

    public String getCaptchaCodeHash() {
        return captchaCodeHash;
    }

    public void setCaptchaCodeHash(String captchaCodeHash) {
        this.captchaCodeHash = captchaCodeHash;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getConsumedAt() {
        return consumedAt;
    }

    public void setConsumedAt(LocalDateTime consumedAt) {
        this.consumedAt = consumedAt;
    }
}

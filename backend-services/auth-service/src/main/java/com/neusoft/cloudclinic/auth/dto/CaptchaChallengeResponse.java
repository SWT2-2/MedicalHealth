package com.neusoft.cloudclinic.auth.dto;

public record CaptchaChallengeResponse(String captchaId, String imageText, long expiresInSeconds) {
}

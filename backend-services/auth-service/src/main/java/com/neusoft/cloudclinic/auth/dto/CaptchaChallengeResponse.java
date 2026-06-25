package com.neusoft.cloudclinic.auth.dto;

public record CaptchaChallengeResponse(String captchaId, String imageDataUri, long expiresInSeconds) {
}

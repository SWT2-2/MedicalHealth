package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class CaptchaService {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 4;
    private static final Duration TTL = Duration.ofMinutes(5);

    private final SecureRandom random = new SecureRandom();
    private final Map<String, CaptchaEntry> entries = new ConcurrentHashMap<>();

    public CaptchaChallengeResponse createChallenge() {
        cleanupExpired();
        String captchaId = UUID.randomUUID().toString();
        String code = randomCode();
        entries.put(captchaId, new CaptchaEntry(code, Instant.now().plus(TTL)));
        return new CaptchaChallengeResponse(captchaId, code, TTL.toSeconds());
    }

    public void verify(String captchaId, String captcha) {
        if (captchaId == null || captchaId.isBlank() || captcha == null || captcha.isBlank()) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
        CaptchaEntry entry = entries.remove(captchaId);
        if (entry == null || entry.expiresAt().isBefore(Instant.now())) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
        String normalized = captcha.trim().toUpperCase(Locale.ROOT);
        if (!entry.code().equals(normalized)) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private void cleanupExpired() {
        Instant now = Instant.now();
        entries.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
    }

    private record CaptchaEntry(String code, Instant expiresAt) {
    }
}

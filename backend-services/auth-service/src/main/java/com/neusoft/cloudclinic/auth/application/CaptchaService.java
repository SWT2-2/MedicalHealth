package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.repository.LoginCaptchaChallengeRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class CaptchaService {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 4;
    private static final int TTL_SECONDS = 300;

    private final LoginCaptchaChallengeRepository challengeRepository;

    public CaptchaService(LoginCaptchaChallengeRepository challengeRepository) {
        this.challengeRepository = challengeRepository;
    }

    @Transactional
    public CaptchaChallengeResponse createChallenge() {
        purgeExpired();
        String captchaCode = randomCode();
        String captchaId = UUID.randomUUID().toString();

        LoginCaptchaChallenge challenge = new LoginCaptchaChallenge();
        challenge.setCaptchaId(captchaId);
        challenge.setCaptchaCodeHash(hash(captchaId, captchaCode));
        challenge.setExpiresAt(LocalDateTime.now().plusSeconds(TTL_SECONDS));
        challengeRepository.save(challenge);

        return new CaptchaChallengeResponse(captchaId, toImageDataUri(captchaCode), TTL_SECONDS);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public void verify(String captchaId, String captcha) {
        if (captchaId == null || captchaId.isBlank() || captcha == null || captcha.isBlank()) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
        LoginCaptchaChallenge challenge = challengeRepository.findByCaptchaId(captchaId.trim())
                .orElseThrow(() -> new BusinessException(ErrorCode.CAPTCHA_INVALID));
        challengeRepository.delete(challenge);
        challengeRepository.flush();
        if (challenge.getConsumedAt() != null || challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
        String normalized = captcha.trim().toUpperCase(Locale.ROOT);
        if (!hash(challenge.getCaptchaId(), normalized).equals(challenge.getCaptchaCodeHash())) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
    }

    @Transactional
    void purgeExpired() {
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.findAll().stream()
                .filter(challenge -> challenge.getExpiresAt().isBefore(now) || challenge.getConsumedAt() != null)
                .forEach(challengeRepository::delete);
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(ThreadLocalRandom.current().nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private String toImageDataUri(String code) {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="130" height="44" viewBox="0 0 130 44">
                  <rect width="130" height="44" rx="8" fill="#f6f8fb"/>
                  <g fill="#dbe4ee">
                    <circle cx="12" cy="10" r="1.2"/><circle cx="26" cy="8" r="1"/><circle cx="42" cy="12" r="1.1"/>
                    <circle cx="68" cy="9" r="1.1"/><circle cx="96" cy="12" r="1"/><circle cx="116" cy="10" r="1.2"/>
                    <circle cx="16" cy="28" r="1"/><circle cx="36" cy="30" r="1.2"/><circle cx="58" cy="27" r="1"/>
                    <circle cx="83" cy="29" r="1.1"/><circle cx="108" cy="31" r="1"/>
                  </g>
                  <text x="65" y="28" text-anchor="middle"
                        font-family="Arial,Helvetica,sans-serif" font-size="20" font-weight="700"
                        letter-spacing="5" fill="#1f3342">%s</text>
                </svg>
                """.formatted(code);
        String encoded = Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
        return "data:image/svg+xml;base64," + encoded;
    }

    private String hash(String captchaId, String captcha) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((captchaId + ":" + captcha).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}

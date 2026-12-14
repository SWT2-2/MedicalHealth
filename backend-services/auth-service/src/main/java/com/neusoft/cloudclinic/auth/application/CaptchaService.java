package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.repository.LoginCaptchaChallengeRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

@Service
public class CaptchaService {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 4;
    private static final int TTL_SECONDS = 300;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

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

    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = BusinessException.class)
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
        challengeRepository.deleteExpiredOrConsumed(LocalDateTime.now());
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(SECURE_RANDOM.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private String toImageDataUri(String code) {
        StringBuilder chars = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            int x = 22 + i * 26 + SECURE_RANDOM.nextInt(5) - 2;
            int y = 27 + SECURE_RANDOM.nextInt(7) - 3;
            int angle = SECURE_RANDOM.nextInt(31) - 15;
            chars.append("<text x=\"").append(x).append("\" y=\"").append(y)
                    .append("\" transform=\"rotate(").append(angle).append(' ').append(x).append(' ').append(y)
                    .append(")\" font-family=\"Arial,Helvetica,sans-serif\" font-size=\"21\" font-weight=\"700\" fill=\"#1f3342\">")
                    .append(code.charAt(i))
                    .append("</text>");
        }
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            int x1 = SECURE_RANDOM.nextInt(30);
            int y1 = 6 + SECURE_RANDOM.nextInt(32);
            int x2 = 100 + SECURE_RANDOM.nextInt(30);
            int y2 = 6 + SECURE_RANDOM.nextInt(32);
            lines.append("<line x1=\"").append(x1).append("\" y1=\"").append(y1)
                    .append("\" x2=\"").append(x2).append("\" y2=\"").append(y2)
                    .append("\" stroke=\"#94a3b8\" stroke-width=\"1.2\" stroke-opacity=\"0.65\"/>");
        }
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="130" height="44" viewBox="0 0 130 44">
                  <rect width="130" height="44" rx="8" fill="#f6f8fb"/>
                  <g>%s</g>
                  <g>%s</g>
                </svg>
                """.formatted(lines.toString(), chars.toString());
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

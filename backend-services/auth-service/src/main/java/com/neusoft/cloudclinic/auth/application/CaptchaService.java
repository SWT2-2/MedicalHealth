package com.neusoft.cloudclinic.auth.application;

import com.neusoft.cloudclinic.auth.domain.LoginCaptchaChallenge;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import com.neusoft.cloudclinic.auth.dto.CaptchaChallengeResponse;
import com.neusoft.cloudclinic.auth.repository.LoginCaptchaChallengeRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.RedisCacheKeys;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class CaptchaService {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 4;
    private static final int TTL_SECONDS = 300;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);
    private static final int IMAGE_WIDTH = 132;
    private static final int IMAGE_HEIGHT = 44;

    private final LoginCaptchaChallengeRepository challengeRepository;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final RedisCacheProperties redisCacheProperties;
    private final ObjectProvider<PlatformTransactionManager> transactionManagerProvider;

    public CaptchaService(LoginCaptchaChallengeRepository challengeRepository) {
        this(challengeRepository, null, new RedisCacheProperties(), null);
    }

    @Autowired
    public CaptchaService(LoginCaptchaChallengeRepository challengeRepository,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            RedisCacheProperties redisCacheProperties,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        this.challengeRepository = challengeRepository;
        this.redisTemplateProvider = redisTemplateProvider;
        this.redisCacheProperties = redisCacheProperties;
        this.transactionManagerProvider = transactionManagerProvider;
    }

    public CaptchaChallengeResponse createChallenge() {
        String captchaCode = randomCode();
        String captchaId = UUID.randomUUID().toString();
        String captchaHash = hash(captchaId, captchaCode);
        if (!storeChallengeInRedis(captchaId, captchaHash)) {
            storeChallengeInDatabase(captchaId, captchaHash);
        }

        return new CaptchaChallengeResponse(captchaId, toImageDataUri(captchaCode), TTL_SECONDS);
    }

    public void verify(String captchaId, String captcha) {
        if (captchaId == null || captchaId.isBlank() || captcha == null || captcha.isBlank()) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
        String normalizedCaptchaId = captchaId.trim();
        String normalizedCaptcha = captcha.trim().toUpperCase(Locale.ROOT);

        if (isRedisEnabled()) {
            StringRedisTemplate template = stringRedisTemplate();
            if (template != null) {
                String storedHash;
                boolean redisFailed = false;
                try {
                    storedHash = template.opsForValue()
                            .getAndDelete(RedisCacheKeys.authCaptcha(normalizedCaptchaId));
                } catch (RuntimeException ex) {
                    log.warn("Redis captcha verification failed; falling back to database", ex);
                    storedHash = null;
                    redisFailed = true;
                }
                if (!redisFailed) {
                    if (storedHash == null) {
                        throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
                    }
                    if (!hash(normalizedCaptchaId, normalizedCaptcha).equals(storedHash)) {
                        throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
                    }
                    return;
                }
            }
        }

        boolean valid = verifyChallengeInDatabase(normalizedCaptchaId, normalizedCaptcha);
        if (!valid) {
            throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
        }
    }

    void purgeExpired() {
        challengeRepository.deleteExpiredOrConsumed(LocalDateTime.now());
    }

    private boolean storeChallengeInRedis(String captchaId, String captchaHash) {
        StringRedisTemplate template = stringRedisTemplate();
        if (template == null) {
            return false;
        }
        try {
            template.opsForValue().set(RedisCacheKeys.authCaptcha(captchaId), captchaHash,
                    Duration.ofSeconds(TTL_SECONDS));
            return true;
        } catch (RuntimeException ex) {
            log.warn("Redis captcha storage failed; falling back to database", ex);
            return false;
        }
    }

    private void storeChallengeInDatabase(String captchaId, String captchaHash) {
        Runnable action = () -> {
            purgeExpired();
            LoginCaptchaChallenge challenge = new LoginCaptchaChallenge();
            challenge.setCaptchaId(captchaId);
            challenge.setCaptchaCodeHash(captchaHash);
            challenge.setExpiresAt(LocalDateTime.now().plusSeconds(TTL_SECONDS));
            challengeRepository.save(challenge);
        };
        PlatformTransactionManager transactionManager = transactionManager();
        if (transactionManager == null) {
            action.run();
            return;
        }
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    private boolean verifyChallengeInDatabase(String captchaId, String normalizedCaptcha) {
        PlatformTransactionManager transactionManager = transactionManager();
        if (transactionManager == null) {
            return verifyChallenge(captchaId, normalizedCaptcha);
        }
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Boolean valid = transactionTemplate.execute(status -> verifyChallenge(captchaId, normalizedCaptcha));
        return Boolean.TRUE.equals(valid);
    }

    private boolean verifyChallenge(String captchaId, String normalizedCaptcha) {
        Optional<LoginCaptchaChallenge> found = challengeRepository.findByCaptchaId(captchaId);
        if (found.isEmpty()) {
            return false;
        }
        LoginCaptchaChallenge challenge = found.get();
        challengeRepository.delete(challenge);
        challengeRepository.flush();
        if (challenge.getConsumedAt() != null || challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            return false;
        }
        return hash(challenge.getCaptchaId(), normalizedCaptcha).equals(challenge.getCaptchaCodeHash());
    }

    private StringRedisTemplate stringRedisTemplate() {
        if (!isRedisEnabled() || redisTemplateProvider == null) {
            return null;
        }
        try {
            return redisTemplateProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            log.warn("Failed to resolve StringRedisTemplate; falling back to database", ex);
            return null;
        }
    }

    private PlatformTransactionManager transactionManager() {
        if (transactionManagerProvider == null) {
            return null;
        }
        try {
            return transactionManagerProvider.getIfAvailable();
        } catch (RuntimeException ex) {
            log.warn("Failed to resolve PlatformTransactionManager; executing without a programmatic transaction", ex);
            return null;
        }
    }

    private boolean isRedisEnabled() {
        return redisCacheProperties != null && redisCacheProperties.isEnabled();
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(SECURE_RANDOM.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private String toImageDataUri(String code) {
        // Raster (PNG) output: an SVG kept the characters as plain <text> nodes, so the challenge
        // could be decoded without any image recognition.
        try {
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(renderPng(code));
        } catch (RuntimeException | IOException ex) {
            log.warn("Raster captcha rendering failed; falling back to an SVG challenge", ex);
            return toSvgImageDataUri(code);
        }
    }

    private byte[] renderPng(String code) throws IOException {
        BufferedImage image = new BufferedImage(IMAGE_WIDTH, IMAGE_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(new Color(246, 249, 252));
            graphics.fillRect(0, 0, IMAGE_WIDTH, IMAGE_HEIGHT);
            for (int i = 0; i < 3; i++) {
                graphics.setColor(new Color(140 + SECURE_RANDOM.nextInt(60), 150 + SECURE_RANDOM.nextInt(60),
                        165 + SECURE_RANDOM.nextInt(50)));
                graphics.drawLine(SECURE_RANDOM.nextInt(40), SECURE_RANDOM.nextInt(IMAGE_HEIGHT),
                        IMAGE_WIDTH - SECURE_RANDOM.nextInt(40), SECURE_RANDOM.nextInt(IMAGE_HEIGHT));
            }
            for (int i = 0; i < code.length(); i++) {
                int x = 16 + i * 28 + SECURE_RANDOM.nextInt(7) - 3;
                int y = 30 + SECURE_RANDOM.nextInt(9) - 4;
                AffineTransform original = graphics.getTransform();
                graphics.rotate(Math.toRadians(SECURE_RANDOM.nextInt(41) - 20), x, y);
                graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 23 + SECURE_RANDOM.nextInt(5)));
                graphics.setColor(new Color(20 + SECURE_RANDOM.nextInt(60), 40 + SECURE_RANDOM.nextInt(60),
                        60 + SECURE_RANDOM.nextInt(70)));
                graphics.drawString(String.valueOf(code.charAt(i)), x, y);
                graphics.setTransform(original);
            }
            for (int i = 0; i < 110; i++) {
                graphics.setColor(new Color(150 + SECURE_RANDOM.nextInt(90), 160 + SECURE_RANDOM.nextInt(80),
                        175 + SECURE_RANDOM.nextInt(70)));
                graphics.fillRect(SECURE_RANDOM.nextInt(IMAGE_WIDTH), SECURE_RANDOM.nextInt(IMAGE_HEIGHT), 2, 2);
            }
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private String toSvgImageDataUri(String code) {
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

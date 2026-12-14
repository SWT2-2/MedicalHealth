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
import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);
    private static final int IMAGE_WIDTH = 132;
    private static final int IMAGE_HEIGHT = 44;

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

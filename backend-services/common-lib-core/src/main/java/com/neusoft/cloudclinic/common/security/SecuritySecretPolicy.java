package com.neusoft.cloudclinic.common.security;

import java.util.List;
import java.util.Locale;

/**
 * Enforces that signing secrets are explicitly configured with a non-default, sufficiently long
 * value. The previous configuration shipped {@code change-me-*} defaults, which meant every
 * deployment shared the same public JWT/service-token keys.
 *
 * <p>Services fail fast at startup instead of silently signing tokens with a known key.</p>
 */
final class SecuritySecretPolicy {

    static final int MIN_LENGTH = 32;

    private static final List<String> FORBIDDEN_FRAGMENTS = List.of(
            "change-me", "changeme", "change_me", "please-change", "default-secret", "example-secret",
            "replace", "placeholder", "generate", "<", ">");

    private SecuritySecretPolicy() {
    }

    static void enforce(String secret, String propertyName, String envName) {
        String reason = rejectionReason(secret);
        if (reason == null) {
            return;
        }
        throw new IllegalStateException(
                "Refusing to start: " + propertyName + " is invalid (" + reason + "). "
                        + "Set " + envName + " to a random value of at least " + MIN_LENGTH
                        + " bytes, for example: openssl rand -hex 32");
    }

    static String rejectionReason(String secret) {
        if (secret == null || secret.isBlank()) {
            return "not configured";
        }
        String normalized = secret.trim().toLowerCase(Locale.ROOT);
        for (String fragment : FORBIDDEN_FRAGMENTS) {
            if (normalized.contains(fragment)) {
                return "still uses a documented demo/default value";
            }
        }
        if (secret.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8).length < MIN_LENGTH) {
            return "shorter than " + MIN_LENGTH + " bytes";
        }
        return null;
    }
}

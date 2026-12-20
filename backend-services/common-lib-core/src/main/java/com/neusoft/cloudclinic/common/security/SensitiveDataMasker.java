package com.neusoft.cloudclinic.common.security;

/**
 * Utility for masking personal data before it is logged, audited or returned to a caller.
 *
 * <p>The masking rules intentionally match the audit masker used by the AI tool callbacks:
 * mobile numbers keep the first three and last four digits, resident id-card numbers keep the
 * first six and last four characters, and names keep only their first code point. The helpers
 * are null safe so callers never have to branch before masking an optional field.</p>
 */
public final class SensitiveDataMasker {

    private static final int PHONE_DIGITS = 11;
    private static final int PHONE_KEEP_START = 3;
    private static final int PHONE_KEEP_END = 4;
    private static final int ID_CARD_KEEP_START = 6;
    private static final int ID_CARD_KEEP_END = 4;
    private static final int KEEP_END = 4;

    private SensitiveDataMasker() {
    }

    /**
     * Masks a mobile phone number. Eleven-digit numbers (with or without separators) keep the
     * first three and last four digits; shorter values are fully or partially masked.
     */
    public static String maskPhone(String value) {
        if (value == null) {
            return "";
        }
        if (value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();
        String digits = trimmed.replaceAll("\\D", "");
        if (digits.length() == PHONE_DIGITS) {
            return digits.substring(0, PHONE_KEEP_START) + "****"
                    + digits.substring(PHONE_DIGITS - PHONE_KEEP_END);
        }
        if (trimmed.length() <= KEEP_END) {
            return "*".repeat(trimmed.length());
        }
        int keepStart = Math.min(PHONE_KEEP_START, trimmed.length() - KEEP_END);
        return trimmed.substring(0, keepStart) + "****" + trimmed.substring(trimmed.length() - KEEP_END);
    }

    /**
     * Masks a resident id-card number (or any document number). The first six and last four
     * characters stay visible; the middle is replaced with asterisks.
     */
    public static String maskIdCard(String value) {
        if (value == null) {
            return "";
        }
        if (value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= KEEP_END) {
            return "*".repeat(trimmed.length());
        }
        int keepStart = Math.min(ID_CARD_KEEP_START, trimmed.length() - ID_CARD_KEEP_END);
        int maskLength = trimmed.length() - keepStart - ID_CARD_KEEP_END;
        return trimmed.substring(0, keepStart) + "*".repeat(maskLength)
                + trimmed.substring(trimmed.length() - ID_CARD_KEEP_END);
    }

    /**
     * Masks a personal name by keeping its first Unicode code point and masking the rest.
     * Single-character names become {@code *}; null becomes an empty string.
     */
    public static String maskName(String value) {
        if (value == null) {
            return "";
        }
        if (value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints <= 1) {
            return "*";
        }
        int firstEnd = trimmed.offsetByCodePoints(0, 1);
        return trimmed.substring(0, firstEnd) + "*".repeat(codePoints - 1);
    }
}

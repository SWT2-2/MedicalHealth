package com.neusoft.cloudclinic.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * MD5 digest helper used only for non-destructive tamper verification of stored content.
 *
 * <p>The digest is not a password hash and must never be used to protect credentials. Null
 * content is treated as an empty string so callers can digest optional clinical fields without
 * branching; verification compares digests in constant time and accepts upper/lower case hex.</p>
 */
public final class ContentDigestUtil {

    public static final String ALGORITHM = "MD5";
    private static final int MD5_HEX_LENGTH = 32;

    private ContentDigestUtil() {
    }

    /** Computes the lower-case hexadecimal MD5 digest of the UTF-8 content. */
    public static String md5Hex(String content) {
        byte[] input = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        try {
            MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
            return HexFormat.of().formatHex(digest.digest(input));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("MD5 digest algorithm is unavailable", ex);
        }
    }

    /** Alias kept for callers that model the value as a content digest. */
    public static String computeDigest(String content) {
        return md5Hex(content);
    }

    /** Returns whether the current content still matches the expected MD5 digest. */
    public static boolean verify(String content, String expectedDigest) {
        if (expectedDigest == null || expectedDigest.isBlank()) {
            return false;
        }
        String normalized = expectedDigest.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() != MD5_HEX_LENGTH || !normalized.matches("[0-9a-f]{32}")) {
            return false;
        }
        byte[] expected = normalized.getBytes(StandardCharsets.UTF_8);
        byte[] actual = md5Hex(content).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    /** Alias for {@link #verify(String, String)}. */
    public static boolean verifyDigest(String content, String expectedDigest) {
        return verify(content, expectedDigest);
    }
}

package com.neusoft.cloudclinic.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Small AES-256-GCM helper for protecting opt-in payload fields.
 *
 * <p>Keys are exactly 32 bytes (AES-256). Every encryption uses a fresh 12-byte random IV and a
 * 128-bit authentication tag, so encrypting the same plaintext twice produces different output
 * and any ciphertext tampering fails decryption. String payloads are standard Base64 of
 * {@code IV || ciphertext+tag}; byte payloads use the same layout.</p>
 */
public final class AesGcmPayloadCipher {

    public static final String ALGORITHM = "AES-256-GCM";
    public static final int KEY_LENGTH_BYTES = 32;
    public static final int IV_LENGTH_BYTES = 12;
    public static final int TAG_LENGTH_BITS = 128;

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private AesGcmPayloadCipher() {
    }

    /** Generates a random Base64-encoded 256-bit key. */
    public static String generateKey() {
        return Base64.getEncoder().encodeToString(generateKeyBytes());
    }

    /** Generates a random 256-bit key as raw bytes. */
    public static byte[] generateKeyBytes() {
        byte[] key = new byte[KEY_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(key);
        return key;
    }

    /** Encrypts UTF-8 plaintext and returns Base64 of {@code IV || ciphertext+tag}. */
    public static String encrypt(String plaintext, String base64Key) {
        if (plaintext == null) {
            throw new IllegalArgumentException("plaintext is required");
        }
        byte[] encrypted = encrypt(plaintext.getBytes(StandardCharsets.UTF_8), decodeKey(base64Key));
        return Base64.getEncoder().encodeToString(encrypted);
    }

    /** Decrypts a Base64 payload produced by {@link #encrypt(String, String)}. */
    public static String decrypt(String payload, String base64Key) {
        if (payload == null) {
            throw new IllegalArgumentException("payload is required");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(payload);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("payload is not valid Base64", ex);
        }
        return new String(decrypt(decoded, decodeKey(base64Key)), StandardCharsets.UTF_8);
    }

    /** Encrypts raw bytes; the returned array is {@code IV || ciphertext+tag}. */
    public static byte[] encrypt(byte[] plaintext, byte[] key) {
        if (plaintext == null) {
            throw new IllegalArgumentException("plaintext is required");
        }
        requireValidKey(key);
        byte[] iv = new byte[IV_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] result = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, result, 0, iv.length);
            System.arraycopy(ciphertext, 0, result, iv.length, ciphertext.length);
            return result;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES-256-GCM encryption is unavailable", ex);
        }
    }

    /** Decrypts raw bytes produced by {@link #encrypt(byte[], byte[])}. */
    public static byte[] decrypt(byte[] payload, byte[] key) {
        if (payload == null) {
            throw new IllegalArgumentException("payload is required");
        }
        requireValidKey(key);
        if (payload.length <= IV_LENGTH_BYTES) {
            throw new IllegalArgumentException("payload is truncated or malformed");
        }
        byte[] iv = Arrays.copyOfRange(payload, 0, IV_LENGTH_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(payload, IV_LENGTH_BYTES, payload.length);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return cipher.doFinal(ciphertext);
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("payload cannot be decrypted or has been tampered with", ex);
        }
    }

    private static byte[] decodeKey(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException("key is required");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("key is not valid Base64", ex);
        }
        requireValidKey(key);
        return key;
    }

    private static void requireValidKey(byte[] key) {
        if (key == null || key.length != KEY_LENGTH_BYTES) {
            throw new IllegalArgumentException("AES-256-GCM requires a 32-byte key");
        }
    }
}

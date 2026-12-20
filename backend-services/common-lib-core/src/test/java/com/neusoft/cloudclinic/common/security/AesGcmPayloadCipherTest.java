package com.neusoft.cloudclinic.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class AesGcmPayloadCipherTest {

    @Test
    void encryptsAndDecryptsWithFreshIv() {
        String key = AesGcmPayloadCipher.generateKey();
        String plaintext = "{\"patientName\":\"张三\",\"phone\":\"13812345678\"}";

        String first = AesGcmPayloadCipher.encrypt(plaintext, key);
        String second = AesGcmPayloadCipher.encrypt(plaintext, key);

        assertThat(first).isNotEqualTo(second);
        assertThat(AesGcmPayloadCipher.decrypt(first, key)).isEqualTo(plaintext);
        assertThat(AesGcmPayloadCipher.decrypt(second, key)).isEqualTo(plaintext);
        assertThat(Base64.getDecoder().decode(first).length)
                .isGreaterThanOrEqualTo(AesGcmPayloadCipher.IV_LENGTH_BYTES);
    }

    @Test
    void tamperingAndWrongKeysAreRejected() {
        byte[] key = AesGcmPayloadCipher.generateKeyBytes();
        byte[] ciphertext = AesGcmPayloadCipher.encrypt("medical-record".getBytes(), key);
        byte[] tampered = ciphertext.clone();
        tampered[tampered.length - 1] ^= 0x01;

        assertThatThrownBy(() -> AesGcmPayloadCipher.decrypt(tampered, key))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AesGcmPayloadCipher.decrypt(ciphertext, AesGcmPayloadCipher.generateKeyBytes()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AesGcmPayloadCipher.encrypt("payload", "c2hvcnQ="))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32-byte");
        assertThatThrownBy(() -> AesGcmPayloadCipher.decrypt("not-base64", AesGcmPayloadCipher.generateKey()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

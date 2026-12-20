package com.neusoft.cloudclinic.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ContentDigestUtilTest {

    @Test
    void computesKnownMd5Digests() {
        assertThat(ContentDigestUtil.md5Hex("hello")).isEqualTo("5d41402abc4b2a76b9719d911017c592");
        assertThat(ContentDigestUtil.computeDigest("hello")).isEqualTo("5d41402abc4b2a76b9719d911017c592");
        assertThat(ContentDigestUtil.md5Hex("")).isEqualTo("d41d8cd98f00b204e9800998ecf8427e");
        assertThat(ContentDigestUtil.md5Hex(null)).isEqualTo("d41d8cd98f00b204e9800998ecf8427e");
        assertThat(ContentDigestUtil.md5Hex("病历核心文本")).hasSize(32);
    }

    @Test
    void verifiesDigestAndDetectsTampering() {
        String content = "主诉：发热三天";
        String digest = ContentDigestUtil.md5Hex(content);

        assertThat(ContentDigestUtil.verify(content, digest)).isTrue();
        assertThat(ContentDigestUtil.verifyDigest(content, digest.toUpperCase())).isTrue();
        assertThat(ContentDigestUtil.verify(content + "，已篡改", digest)).isFalse();
        assertThat(ContentDigestUtil.verify(content, "not-a-digest")).isFalse();
        assertThat(ContentDigestUtil.verify(content, null)).isFalse();
        assertThat(ContentDigestUtil.verify(content, "d41d8cd98f00b204e9800998ecf8427e")).isFalse();
    }
}

package com.neusoft.cloudclinic.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecuritySecretPolicyTest {

    @Test
    void rejectsBlankSecret() {
        assertThat(SecuritySecretPolicy.rejectionReason(null)).isEqualTo("not configured");
        assertThat(SecuritySecretPolicy.rejectionReason("   ")).isEqualTo("not configured");
    }

    @Test
    void rejectsShortSecret() {
        assertThat(SecuritySecretPolicy.rejectionReason("short-secret")).isEqualTo("shorter than 32 bytes");
    }

    @Test
    void rejectsDocumentedDemoValues() {
        assertThat(SecuritySecretPolicy.rejectionReason("change-me-change-me-change-me-change-me"))
                .isEqualTo("still uses a documented demo/default value");
        assertThat(SecuritySecretPolicy.rejectionReason("replace-with-at-least-32-byte-jwt-secret"))
                .isEqualTo("still uses a documented demo/default value");
        assertThat(SecuritySecretPolicy.rejectionReason("<generate with openssl rand -hex 32>"))
                .isEqualTo("still uses a documented demo/default value");
    }

    @Test
    void acceptsRandomLongSecret() {
        assertThat(SecuritySecretPolicy.rejectionReason("5f2c9d1e8a7b4c3d6e0f1a2b3c4d5e6f")).isNull();
    }

    @Test
    void enforceFailsFastWithActionableMessage() {
        assertThatThrownBy(() -> SecuritySecretPolicy.enforce("", "cloudclinic.jwt.signing-secret",
                "JWT_SIGNING_SECRET"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cloudclinic.jwt.signing-secret")
                .hasMessageContaining("JWT_SIGNING_SECRET")
                .hasMessageContaining("openssl rand -hex 32");
    }
}

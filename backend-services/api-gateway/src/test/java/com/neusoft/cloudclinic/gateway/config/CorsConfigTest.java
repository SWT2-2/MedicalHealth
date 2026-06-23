package com.neusoft.cloudclinic.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;

class CorsConfigTest {

    @Test
    @DisplayName("允许本地开发源与 REST 方法")
    void localOriginsAndMethods() {
        CorsConfiguration configuration = new CorsConfig().browserCorsConfiguration();

        assertThat(configuration.getAllowedOrigins()).contains(
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://host.docker.internal:5173",
                "http://localhost:3000",
                "http://127.0.0.1:3000",
                "http://localhost:15173",
                "http://127.0.0.1:15173",
                "http://host.docker.internal:15173",
                "http://162.243.120.49:15173",
                "http://161.35.112.123:15173",
                "http://134.122.112.55:15173");
        assertThat(configuration.getAllowedMethods()).contains("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    }

    @Test
    @DisplayName("允许 WebSocket 协议 header 并暴露 trace 与账号 header")
    void websocketHeaders() {
        CorsConfiguration configuration = new CorsConfig().browserCorsConfiguration();

        assertThat(configuration.getAllowedHeaders()).contains(
                HttpHeaders.AUTHORIZATION, "Idempotency-Key", "Sec-WebSocket-Protocol");
        assertThat(configuration.getExposedHeaders()).contains(
                "X-Trace-Id",
                "X-Account-Id",
                "X-Active-Role",
                "X-Tenant",
                "X-Permissions-Version");
    }
}

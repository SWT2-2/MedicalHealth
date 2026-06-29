package com.neusoft.cloudclinic.gateway.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

@Configuration
public class CorsConfig {

    @Bean
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration configuration = browserCorsConfiguration();
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        source.registerCorsConfiguration("/ws/**", configuration);
        return new CorsWebFilter(source);
    }

    CorsConfiguration browserCorsConfiguration() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(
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
                "http://134.122.112.55:15173"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        configuration.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION,
                HttpHeaders.CONTENT_TYPE,
                "X-Trace-Id",
                "X-Active-Role",
                "X-Tenant",
                "X-Permissions-Version",
                "Idempotency-Key",
                "Sec-WebSocket-Protocol"));
        configuration.setExposedHeaders(List.of(
                "X-Trace-Id",
                "X-Account-Id",
                "X-Active-Role",
                "X-Tenant",
                "X-Permissions-Version"));
        return configuration;
    }
}

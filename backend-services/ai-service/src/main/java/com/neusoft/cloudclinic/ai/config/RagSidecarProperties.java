package com.neusoft.cloudclinic.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection settings for the optional Phase 2 TCM pharmacopoeia RAG sidecar ({@code ai-rag-sidecar}).
 *
 * <p>The sidecar is disabled by default and is strictly read-only enrichment: {@code enabled=false}
 * makes {@code RagSidecarClient} return an empty result without any HTTP traffic. The timeouts are
 * deliberately tight (1s connect / 2s read) because the sidecar is never a blocking dependency of a
 * clinical workflow.</p>
 */
@ConfigurationProperties(prefix = "cloudclinic.ai.rag-sidecar")
public class RagSidecarProperties {

    private boolean enabled = false;
    private String baseUrl = "http://127.0.0.1:8121";
    private long connectTimeoutMs = 1000;
    private long readTimeoutMs = 2000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public long getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(long connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public long getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(long readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }
}

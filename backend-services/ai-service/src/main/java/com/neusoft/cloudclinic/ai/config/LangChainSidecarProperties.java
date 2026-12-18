package com.neusoft.cloudclinic.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection settings for the optional Phase 2 Python LangGraph triage sidecar.
 *
 * <p>The sidecar is disabled by default: {@code enabled=false} keeps the ai-service on the pure
 * Spring AI path and makes {@code LangChainSidecarClient} return {@link java.util.Optional#empty()}
 * without any HTTP traffic. Timeouts are deliberately tighter than the seven downstream services
 * because the sidecar is best-effort orchestration enrichment, never a blocking dependency.</p>
 */
@ConfigurationProperties(prefix = "cloudclinic.ai.langchain-sidecar")
public class LangChainSidecarProperties {

    private boolean enabled = false;
    private String baseUrl = "http://127.0.0.1:8120";
    private long connectTimeoutMs = 1500;
    private long readTimeoutMs = 5000;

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
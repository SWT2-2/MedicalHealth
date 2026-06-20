package com.neusoft.cloudclinic.medicalrecord.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "services.ai")
public class AiClientProperties {
    private String baseUrl = "http://ai-service:8112";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

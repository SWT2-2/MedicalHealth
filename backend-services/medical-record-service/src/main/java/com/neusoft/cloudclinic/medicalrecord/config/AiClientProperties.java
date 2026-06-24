package com.neusoft.cloudclinic.medicalrecord.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "services.ai")
public class AiClientProperties {
    private String baseUrl = "http://127.0.0.1:8112";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

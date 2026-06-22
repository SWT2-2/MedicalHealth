package com.neusoft.cloudclinic.billing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.billing.registration")
public class RegistrationClientProperties {

    private String baseUrl = "http://registration-service:8104";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

package com.neusoft.cloudclinic.pharmacy.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.clients.billing")
public class BillingClientProperties {
    private String baseUrl = "http://127.0.0.1:8109";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

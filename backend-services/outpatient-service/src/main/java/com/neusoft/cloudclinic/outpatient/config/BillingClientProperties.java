package com.neusoft.cloudclinic.outpatient.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.outpatient.billing")
public class BillingClientProperties {

    private String baseUrl = "http://billing-service:8109";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

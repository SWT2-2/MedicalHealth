package com.neusoft.cloudclinic.registration.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.registration.outpatient")
public class OutpatientClientProperties {

    private String baseUrl = "http://outpatient-service:8105";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

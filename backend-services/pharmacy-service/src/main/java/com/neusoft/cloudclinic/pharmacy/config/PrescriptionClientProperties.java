package com.neusoft.cloudclinic.pharmacy.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.clients.prescription")
public class PrescriptionClientProperties {
    private String baseUrl = "http://127.0.0.1:8108";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

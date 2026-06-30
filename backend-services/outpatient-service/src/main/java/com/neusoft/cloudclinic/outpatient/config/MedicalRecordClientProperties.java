package com.neusoft.cloudclinic.outpatient.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.outpatient.medical-record")
public class MedicalRecordClientProperties {

    private String baseUrl = "http://127.0.0.1:8111";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

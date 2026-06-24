package com.neusoft.cloudclinic.patient.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.patient.catalog")
public class CatalogClientProperties {
    private String baseUrl = "http://127.0.0.1:8102";
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
}

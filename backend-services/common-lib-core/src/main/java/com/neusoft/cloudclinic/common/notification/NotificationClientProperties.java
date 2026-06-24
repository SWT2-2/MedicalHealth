package com.neusoft.cloudclinic.common.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.notification")
public class NotificationClientProperties {

    private String baseUrl = "http://127.0.0.1:8113";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

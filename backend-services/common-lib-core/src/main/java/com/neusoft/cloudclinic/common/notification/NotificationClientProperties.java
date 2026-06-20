package com.neusoft.cloudclinic.common.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cloudclinic.notification")
public class NotificationClientProperties {

    private String baseUrl = "http://notification-service:8111";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

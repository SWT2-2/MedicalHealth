package com.neusoft.cloudclinic.medicaltech.config;

import com.neusoft.cloudclinic.common.notification.NotificationClientProperties;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class NotificationClientConfig {

    @Bean
    public NotificationPublishClient notificationPublishClient(NotificationClientProperties properties,
            ServiceTokenProvider serviceTokenProvider) {
        return new NotificationPublishClient(RestClient.builder(), properties, serviceTokenProvider,
                "medical-tech-service");
    }
}

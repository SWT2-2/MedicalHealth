package com.neusoft.cloudclinic.medicalrecord.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.notification.NotificationClientProperties;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    @Qualifier("aiRestClient")
    public RestClient aiRestClient(AiClientProperties properties, ObjectMapper objectMapper) {
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    @Bean
    public NotificationPublishClient notificationPublishClient(NotificationClientProperties properties,
            ServiceTokenProvider serviceTokenProvider) {
        return new NotificationPublishClient(RestClient.builder(), properties, serviceTokenProvider,
                "medical-record-service");
    }
}

package com.neusoft.cloudclinic.pharmacy.config;

import com.neusoft.cloudclinic.common.notification.NotificationClientProperties;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    @Qualifier("billingRestClient")
    public RestClient billingRestClient(BillingClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    @Qualifier("prescriptionRestClient")
    public RestClient prescriptionRestClient(PrescriptionClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    public NotificationPublishClient notificationPublishClient(NotificationClientProperties properties,
            ServiceTokenProvider serviceTokenProvider) {
        return new NotificationPublishClient(RestClient.builder(), properties, serviceTokenProvider,
                "pharmacy-service");
    }
}

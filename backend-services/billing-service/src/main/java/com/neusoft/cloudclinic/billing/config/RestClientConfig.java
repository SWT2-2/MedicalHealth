package com.neusoft.cloudclinic.billing.config;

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
    @Qualifier("registrationRestClient")
    public RestClient registrationRestClient(RegistrationClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    @Qualifier("medicalTechRestClient")
    public RestClient medicalTechRestClient(MedicalTechClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    @Qualifier("treatmentRestClient")
    public RestClient treatmentRestClient(TreatmentClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    @Qualifier("prescriptionRestClient")
    public RestClient prescriptionRestClient(PrescriptionClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    @Qualifier("pharmacyRestClient")
    public RestClient pharmacyRestClient(PharmacyClientProperties properties) {
        return RestClient.builder().baseUrl(properties.getBaseUrl()).build();
    }

    @Bean
    public NotificationPublishClient notificationPublishClient(NotificationClientProperties properties,
            ServiceTokenProvider serviceTokenProvider) {
        return new NotificationPublishClient(RestClient.builder(), properties, serviceTokenProvider, "billing-service");
    }
}

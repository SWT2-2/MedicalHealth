package com.neusoft.cloudclinic.outpatient.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    @Qualifier("billingRestClient")
    public RestClient billingRestClient(BillingClientProperties properties, ObjectMapper objectMapper) {
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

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
    @Qualifier("patientRestClient")
    public RestClient patientRestClient(PatientClientProperties properties, ObjectMapper objectMapper) {
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    @Bean
    @Qualifier("registrationRestClient")
    public RestClient registrationRestClient(RegistrationClientProperties properties, ObjectMapper objectMapper) {
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    @Bean
    @Qualifier("medicalRecordRestClient")
    public RestClient medicalRecordRestClient(MedicalRecordClientProperties properties, ObjectMapper objectMapper) {
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }
}

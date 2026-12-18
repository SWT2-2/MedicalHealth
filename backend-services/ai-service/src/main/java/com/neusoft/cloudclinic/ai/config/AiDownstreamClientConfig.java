package com.neusoft.cloudclinic.ai.config;

import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiMedicalRecordClient;
import com.neusoft.cloudclinic.ai.client.AiMedicalTechClient;
import com.neusoft.cloudclinic.ai.client.AiOutpatientClient;
import com.neusoft.cloudclinic.ai.client.AiPatientClient;
import com.neusoft.cloudclinic.ai.client.AiPrescriptionClient;
import com.neusoft.cloudclinic.ai.client.AiRegistrationClient;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds one {@link RestClient} per downstream service with the shared connect/read timeouts from
 * {@link AiDownstreamProperties}.
 */
@Configuration
public class AiDownstreamClientConfig {

    @Bean
    @Qualifier("aiCatalogRestClient")
    public RestClient aiCatalogRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getCatalog(), objectMapper);
    }

    @Bean
    @Qualifier("aiPatientRestClient")
    public RestClient aiPatientRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getPatient(), objectMapper);
    }

    @Bean
    @Qualifier("aiOutpatientRestClient")
    public RestClient aiOutpatientRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getOutpatient(), objectMapper);
    }

    @Bean
    @Qualifier("aiMedicalTechRestClient")
    public RestClient aiMedicalTechRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getMedicalTech(), objectMapper);
    }

    @Bean
    @Qualifier("aiRegistrationRestClient")
    public RestClient aiRegistrationRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getRegistration(), objectMapper);
    }

    @Bean
    @Qualifier("aiPrescriptionRestClient")
    public RestClient aiPrescriptionRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getPrescription(), objectMapper);
    }

    @Bean
    @Qualifier("aiMedicalRecordRestClient")
    public RestClient aiMedicalRecordRestClient(AiDownstreamProperties properties, ObjectMapper objectMapper) {
        return restClient(properties, properties.getMedicalRecord(), objectMapper);
    }

    @Bean
    public AiCatalogClient aiCatalogClient(@Qualifier("aiCatalogRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiCatalogClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiPatientClient aiPatientClient(@Qualifier("aiPatientRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiPatientClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiOutpatientClient aiOutpatientClient(@Qualifier("aiOutpatientRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiOutpatientClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiMedicalTechClient aiMedicalTechClient(@Qualifier("aiMedicalTechRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiMedicalTechClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiRegistrationClient aiRegistrationClient(
            @Qualifier("aiRegistrationRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiRegistrationClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiPrescriptionClient aiPrescriptionClient(
            @Qualifier("aiPrescriptionRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiPrescriptionClient(restClient, serviceTokenProvider, objectMapper);
    }

    @Bean
    public AiMedicalRecordClient aiMedicalRecordClient(
            @Qualifier("aiMedicalRecordRestClient") RestClient restClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        return new AiMedicalRecordClient(restClient, serviceTokenProvider, objectMapper);
    }

    private RestClient restClient(AiDownstreamProperties global, AiDownstreamProperties.Downstream downstream,
            ObjectMapper objectMapper) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(global.getConnectTimeoutMs()))
                .build());
        requestFactory.setReadTimeout(Duration.ofMillis(global.getReadTimeoutMs()));
        return RestClient.builder()
                .baseUrl(downstream.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
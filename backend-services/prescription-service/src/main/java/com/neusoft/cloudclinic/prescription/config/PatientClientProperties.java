package com.neusoft.cloudclinic.prescription.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Endpoint of the trusted patient-service used by the deterministic CDSS engine to resolve
 * demographics (gender / birth date) and allergy history inside the service trust boundary.
 *
 * <p>The default targets the compose service name and port declared in
 * {@code backend-services/docker-compose.yml} ({@code patient-service:8103}); deployments override it
 * through {@code PATIENT_SERVICE_URL}.</p>
 */
@ConfigurationProperties(prefix = "cloudclinic.prescription.patient")
public class PatientClientProperties {

    private String baseUrl = "http://patient-service:8103";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}

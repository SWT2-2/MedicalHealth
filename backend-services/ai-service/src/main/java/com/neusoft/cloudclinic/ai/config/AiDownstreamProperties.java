package com.neusoft.cloudclinic.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Base URLs and HTTP timeouts for the seven downstream services called by the AI assistants.
 *
 * <p>Each {@code base-url} maps one of the {@code *_SERVICE_URL} environment variables that
 * {@code backend-services/docker-compose.yml} already propagates through {@code x-backend-env}.</p>
 */
@ConfigurationProperties(prefix = "cloudclinic.ai.downstream")
public class AiDownstreamProperties {

    private long connectTimeoutMs = 3000;
    private long readTimeoutMs = 8000;
    private final Downstream catalog = new Downstream();
    private final Downstream patient = new Downstream();
    private final Downstream outpatient = new Downstream();
    private final Downstream medicalTech = new Downstream();
    private final Downstream registration = new Downstream();
    private final Downstream prescription = new Downstream();
    private final Downstream medicalRecord = new Downstream();

    public static class Downstream {
        private String baseUrl = "http://127.0.0.1:8080";

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }
    }

    public long getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(long connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public long getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(long readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public Downstream getCatalog() {
        return catalog;
    }

    public Downstream getPatient() {
        return patient;
    }

    public Downstream getOutpatient() {
        return outpatient;
    }

    public Downstream getMedicalTech() {
        return medicalTech;
    }

    public Downstream getRegistration() {
        return registration;
    }

    public Downstream getPrescription() {
        return prescription;
    }

    public Downstream getMedicalRecord() {
        return medicalRecord;
    }
}
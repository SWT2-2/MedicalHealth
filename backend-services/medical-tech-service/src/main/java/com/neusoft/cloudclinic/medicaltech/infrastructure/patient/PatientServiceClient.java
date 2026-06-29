package com.neusoft.cloudclinic.medicaltech.infrastructure.patient;

import com.fasterxml.jackson.databind.JsonNode;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PatientServiceClient {

    private static final Logger log = LoggerFactory.getLogger(PatientServiceClient.class);
    private static final String CALLER_SERVICE = "medical-tech-service";
    private static final String TARGET_SERVICE = "patient-service";
    private static final String SCOPE = "patient.summary.read";

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public PatientServiceClient(RestClient.Builder restClientBuilder, ServiceTokenProvider serviceTokenProvider,
            @Value("${services.patient.base-url:http://127.0.0.1:8103}") String patientBaseUrl) {
        this.restClient = restClientBuilder.baseUrl(patientBaseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public String patientName(Long patientId, String traceId) {
        if (patientId == null) {
            return null;
        }
        String activeTraceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SCOPE, activeTraceId, null);
            JsonNode response = restClient.get()
                    .uri("/api/internal/patient/{patientId}/summary", patientId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, activeTraceId)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode data = response == null ? null : response.get("data");
            if (data == null || data.isNull()) {
                return null;
            }
            String realName = data.path("realName").asText(null);
            if (realName != null && !realName.isBlank()) {
                return realName;
            }
            String patientName = data.path("patientName").asText(null);
            return patientName == null || patientName.isBlank() ? null : patientName;
        } catch (RestClientException ex) {
            log.warn("Failed to load patient summary, patientId={}", patientId, ex);
            return null;
        }
    }
}

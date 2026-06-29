package com.neusoft.cloudclinic.outpatient.infrastructure.patient;

import com.fasterxml.jackson.databind.JsonNode;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.outpatient.dto.PatientSummaryResponse;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PatientServiceClient {

    private static final String CALLER_SERVICE = "outpatient-service";
    private static final String TARGET_SERVICE = "patient-service";

    private final RestClient patientRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public PatientServiceClient(@Qualifier("patientRestClient") RestClient patientRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.patientRestClient = patientRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public PatientSummaryResponse getSummary(Long visitCaseId, Long patientId, String traceId) {
        String activeTraceId = activeTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "patient.summary.read",
                activeTraceId, null);
        try {
            JsonNode response = patientRestClient.get()
                    .uri("/api/internal/patient/pre-consultations/visit-cases/{visitCaseId}/summary", visitCaseId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, activeTraceId)
                    .retrieve()
                    .body(JsonNode.class);
            if (response != null && response.get("data") != null && !response.get("data").isNull()) {
                PatientSummaryResponse summary = readPatientSummary(response.get("data"), patientId);
                if (summary.patientName() != null && !summary.patientName().isBlank()) {
                    return summary;
                }
            }
        } catch (RestClientException e) {
            return getProfileSummary(patientId, activeTraceId);
        }
        return getProfileSummary(patientId, activeTraceId);
    }

    private PatientSummaryResponse getProfileSummary(Long patientId, String traceId) {
        if (patientId == null) {
            return new PatientSummaryResponse(null, null);
        }
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "patient.summary.read",
                traceId, null);
        try {
            JsonNode response = patientRestClient.get()
                    .uri("/api/internal/patient/{patientId}/summary", patientId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                return new PatientSummaryResponse(patientId, null);
            }
            return readPatientSummary(response.get("data"), patientId);
        } catch (RestClientException e) {
            return new PatientSummaryResponse(patientId, null);
        }
    }

    private PatientSummaryResponse readPatientSummary(JsonNode data, Long fallbackPatientId) {
        String name = data.path("patientName").asText(null);
        if (name == null || name.isBlank()) {
            name = data.path("realName").asText(null);
        }
        Long id = data.path("patientId").canConvertToLong() ? data.path("patientId").asLong() : fallbackPatientId;
        return new PatientSummaryResponse(id, name);
    }

    private String activeTraceId(String traceId) {
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}

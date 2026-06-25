package com.neusoft.cloudclinic.outpatient.infrastructure.patient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.outpatient.dto.PatientSummaryResponse;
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
    private final ObjectMapper objectMapper;

    public PatientServiceClient(@Qualifier("patientRestClient") RestClient patientRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.patientRestClient = patientRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public PatientSummaryResponse getSummary(Long visitCaseId, Long patientId, String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "patient.summary.read",
                traceId, null);
        try {
            JsonNode response = patientRestClient.get()
                    .uri("/api/internal/patient/pre-consultations/visit-cases/{visitCaseId}/summary", visitCaseId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                return new PatientSummaryResponse(patientId, null);
            }
            return objectMapper.convertValue(response.get("data"), PatientSummaryResponse.class);
        } catch (RestClientException e) {
            return new PatientSummaryResponse(patientId, null);
        }
    }
}

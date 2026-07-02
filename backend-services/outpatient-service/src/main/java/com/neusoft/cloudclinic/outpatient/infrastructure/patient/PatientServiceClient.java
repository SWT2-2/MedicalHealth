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
        return getSummary(visitCaseId, null, patientId, traceId);
    }

    public PatientSummaryResponse getSummary(Long visitCaseId, Long registrationId, Long patientId, String traceId) {
        String activeTraceId = activeTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "patient.summary.read",
                activeTraceId, null);
        PatientSummaryResponse visitSummary = getPreConsultationSummary(
                "/api/internal/patient/pre-consultations/visit-cases/{id}/summary", visitCaseId, patientId,
                activeTraceId, token);
        if (hasPreConsultation(visitSummary)) {
            return visitSummary;
        }
        PatientSummaryResponse registrationSummary = getPreConsultationSummary(
                "/api/internal/patient/pre-consultations/registrations/{id}/summary", registrationId, patientId,
                activeTraceId, token);
        if (hasPreConsultation(registrationSummary)) {
            return registrationSummary;
        }
        if (visitSummary != null && visitSummary.patientName() != null && !visitSummary.patientName().isBlank()) {
            return visitSummary;
        }
        if (registrationSummary != null && registrationSummary.patientName() != null
                && !registrationSummary.patientName().isBlank()) {
            return registrationSummary;
        }
        return getProfileSummary(patientId, activeTraceId);
    }

    private PatientSummaryResponse getPreConsultationSummary(String uri, Long id, Long patientId, String traceId,
            String token) {
        if (id == null) {
            return null;
        }
        try {
            JsonNode response = patientRestClient.get()
                    .uri(uri, id)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .retrieve()
                    .body(JsonNode.class);
            if (response != null && response.get("data") != null && !response.get("data").isNull()) {
                return readPatientSummary(response.get("data"), patientId);
            }
        } catch (RestClientException e) {
            return null;
        }
        return null;
    }

    private boolean hasPreConsultation(PatientSummaryResponse summary) {
        return summary != null && summary.preConsultationSessionId() != null;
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
        return new PatientSummaryResponse(id, name,
                data.path("sessionId").canConvertToLong() ? data.path("sessionId").asLong() : null,
                text(data, "chiefComplaint"),
                text(data, "symptomDescription"),
                text(data, "medicalHistory"),
                text(data, "conversationSummary"),
                text(data, "triageSummary"),
                text(data, "ragHitSummary"),
                text(data, "urgency"),
                parseDateTime(text(data, "updatedAt")));
    }

    private String text(JsonNode data, String field) {
        String value = data.path(field).asText(null);
        return value == null || value.isBlank() ? null : value;
    }

    private java.time.LocalDateTime parseDateTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.time.LocalDateTime.parse(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String activeTraceId(String traceId) {
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}

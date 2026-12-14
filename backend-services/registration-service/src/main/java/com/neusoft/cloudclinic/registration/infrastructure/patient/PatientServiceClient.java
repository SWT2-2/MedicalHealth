package com.neusoft.cloudclinic.registration.infrastructure.patient;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PatientServiceClient {

    private static final String CALLER_SERVICE = "registration-service";
    private static final String TARGET_SERVICE = "patient-service";
    private final RestClient patientRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public PatientServiceClient(@Qualifier("patientRestClient") RestClient patientRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.patientRestClient = patientRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void bindPreConsultationToRegistration(Long sessionId, Long registrationId, Long patientId,
            String traceId) {
        if (sessionId == null) {
            return;
        }
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "patient.preconsultation.bind", traceId, null);
        try {
            patientRestClient.post()
                    .uri("/api/internal/patient/pre-consultations/bind-registration")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .body(new BindPreConsultationCommand(sessionId, registrationId, null, patientId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            // Binding is a read-model collaboration. Registration remains valid and outbox events allow retry tooling.
        }
    }

    public PatientSummary readPatientSummary(Long patientId, String traceId) {
        if (patientId == null) {
            return null;
        }
        String activeTraceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "patient.summary.read", activeTraceId, null);
        try {
            Map<?, ?> response = patientRestClient.get()
                    .uri("/api/internal/patient/{patientId}/summary", patientId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, activeTraceId)
                    .retrieve()
                    .body(Map.class);
            Object data = response == null ? null : response.get("data");
            if (data instanceof Map<?, ?> dataMap) {
                return new PatientSummary(asLong(dataMap.get("patientId")),
                        stringValue(dataMap.get("patientNo")),
                        stringValue(dataMap.get("realName")),
                        stringValue(dataMap.get("phone")));
            }
            return null;
        } catch (RestClientException | IllegalArgumentException e) {
            return null;
        }
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return value == null || value.toString().isBlank() ? null : Long.valueOf(value.toString());
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    public record BindPreConsultationCommand(Long sessionId, Long registrationId, Long visitCaseId,
            Long patientId) {
    }

    public record PatientSummary(Long patientId, String patientNo, String realName, String phone) {
    }
}

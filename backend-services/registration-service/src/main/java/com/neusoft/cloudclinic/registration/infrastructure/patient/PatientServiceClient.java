package com.neusoft.cloudclinic.registration.infrastructure.patient;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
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

    /**
     * Strict variant used by the AI registration flow: failures are propagated so the caller can
     * compensate (cancel the unpaid bill and release the schedule quota) instead of silently
     * leaving an unbound registration behind.
     */
    public void bindPreConsultationToRegistrationStrict(Long sessionId, Long registrationId, Long patientId,
            String traceId) {
        if (sessionId == null) {
            return;
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "patient.preconsultation.bind", effectiveTraceId, null);
        try {
            patientRestClient.post()
                    .uri("/api/internal/patient/pre-consultations/bind-registration")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .body(new BindPreConsultationCommand(sessionId, registrationId, null, patientId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "patient-service pre-consultation binding failed");
        }
    }

    /**
     * Read-only pre-check performed <em>before</em> the schedule quota is locked and the
     * registration bill is created. A non-bindable session must be rejected with zero side effects.
     */
    public PreConsultationBindableCheck validatePreConsultationBindable(Long sessionId, Long patientId,
            String traceId) {
        if (sessionId == null || patientId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "sessionId 与 patientId 不能为空");
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "patient.summary.read", effectiveTraceId, null);
        try {
            Map<?, ?> response = patientRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/internal/patient/pre-consultations/{sessionId}/validate-bindable")
                            .queryParam("patientId", patientId)
                            .build(sessionId))
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .retrieve()
                    .body(Map.class);
            Object data = response == null ? null : response.get("data");
            if (!(data instanceof Map<?, ?> dataMap)) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "patient-service validate-bindable returned empty response");
            }
            return new PreConsultationBindableCheck(asLong(dataMap.get("sessionId")),
                    asLong(dataMap.get("patientId")),
                    Boolean.TRUE.equals(dataMap.get("bindable")),
                    stringValue(dataMap.get("reason")),
                    asLong(dataMap.get("registrationId")));
        } catch (RestClientException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "patient-service validate-bindable failed");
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

    public record PreConsultationBindableCheck(Long sessionId, Long patientId, boolean bindable, String reason,
            Long registrationId) {
    }

    public record PatientSummary(Long patientId, String patientNo, String realName, String phone) {
    }
}

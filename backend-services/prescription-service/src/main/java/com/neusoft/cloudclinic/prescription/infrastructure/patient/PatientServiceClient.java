package com.neusoft.cloudclinic.prescription.infrastructure.patient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.prescription.config.PatientClientProperties;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Trusted client for the internal patient summary.
 *
 * <p>Uses the platform service token plus the {@link InternalActorEnvelope} actor headers so the
 * patient-service can enforce its own read policy (patient self-service, doctor/admin, pharmacy
 * read-only). Any downstream failure or a 404 degrades gracefully to {@code null} so that the CDSS
 * engine can mark the affected dimensions as {@code UNASSESSABLE} instead of failing the whole
 * prescription review.</p>
 */
@Component
public class PatientServiceClient {

    private static final Logger log = LoggerFactory.getLogger(PatientServiceClient.class);
    private static final String CALLER_SERVICE = "prescription-service";
    private static final String TARGET_SERVICE = "patient-service";
    private static final String SUMMARY_SCOPE = "patient.summary.read";

    private final RestClient patientRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public PatientServiceClient(PatientClientProperties properties, ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper) {
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
        this.patientRestClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    /**
     * Resolves the internal patient summary, never throwing on downstream failures.
     *
     * @return the summary, or {@code null} when the patient does not exist, the caller is not
     *         allowed to read it, or patient-service is unavailable.
     */
    public PatientSummary getPatientSummary(Long patientId, InternalActorEnvelope actor, String traceId) {
        if (patientId == null) {
            return null;
        }
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SUMMARY_SCOPE,
                    effectiveTraceId, null);
            RestClient.RequestHeadersSpec<?> spec = patientRestClient.get()
                    .uri("/api/internal/patient/{patientId}/summary", patientId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId);
            if (actor != null) {
                InternalActorHeaders.toHeaderMap(actor).forEach(spec::header);
            }
            JsonNode response = spec.retrieve().body(JsonNode.class);
            JsonNode data = response == null ? null : response.get("data");
            if (data == null || data.isNull()) {
                return null;
            }
            return new PatientSummary(asLong(data.get("patientId")), text(data, "realName"), text(data, "gender"),
                    date(data.get("birthDate")), text(data, "allergyHistory"),
                    text(data, "pastMedicalHistory"));
        } catch (RestClientException e) {
            // Degrade to UNASSESSABLE instead of leaking a 5xx to the prescribing doctor. Only the
            // patient id is logged, never the allergy history or any other clinical payload.
            log.warn("patient-service summary unavailable: patientId={} reason={}", patientId,
                    e.getClass().getSimpleName());
            return null;
        }
    }

    private Long asLong(JsonNode value) {
        return value == null || value.isNull() ? null : value.asLong();
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private LocalDate date(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        try {
            return LocalDate.parse(value.asText());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Internal patient snapshot used by the CDSS population-safety dimension.
     */
    public record PatientSummary(Long patientId, String realName, String gender, LocalDate birthDate,
            String allergyHistory, String pastMedicalHistory) {
    }
}

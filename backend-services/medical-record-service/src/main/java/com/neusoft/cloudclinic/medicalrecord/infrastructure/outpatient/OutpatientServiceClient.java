package com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyCaseArchivedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.VisitCaseSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class OutpatientServiceClient {

    private static final Logger log = LoggerFactory.getLogger(OutpatientServiceClient.class);
    private static final String CALLER_SERVICE = "medical-record-service";
    private static final String TARGET_SERVICE = "outpatient-service";
    private static final String SCOPE = "outpatient.visit.apply-case-archived";

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public OutpatientServiceClient(RestClient.Builder restClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            ObjectMapper objectMapper,
            @Value("${services.outpatient.base-url:http://127.0.0.1:8105}") String outpatientBaseUrl) {
        this.restClient = restClientBuilder.baseUrl(outpatientBaseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public VisitCaseSnapshot getVisitCase(Long visitCaseId, String traceId) {
        String requestTraceId = traceId == null || traceId.isBlank()
                ? "medical-record-visit-case-" + visitCaseId : traceId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "outpatient.visit.read", requestTraceId, null);
        JsonNode response = restClient.get()
                .uri("/api/internal/outpatient/visit-cases/{visitCaseId}", visitCaseId)
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, requestTraceId)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.get("data") == null || response.get("data").isNull()) {
            return null;
        }
        return objectMapper.convertValue(response.get("data"), VisitCaseSnapshot.class);
    }

    public boolean applyCaseArchived(ApplyCaseArchivedEventRequest request) {
        String traceId = request.traceId() == null || request.traceId().isBlank()
                ? "medical-record-case-archived-" + request.visitCaseId()
                : request.traceId();
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SCOPE, traceId, null);
            restClient.post()
                    .uri("/api/internal/outpatient/case-archived-events")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException ex) {
            log.warn("Failed to sync case archive to outpatient visitCaseId={}", request.visitCaseId(), ex);
            return false;
        }
    }
}

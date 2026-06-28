package com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyCaseArchivedEventRequest;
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

    public OutpatientServiceClient(RestClient.Builder restClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            @Value("${services.outpatient.base-url:http://127.0.0.1:8105}") String outpatientBaseUrl) {
        this.restClient = restClientBuilder.baseUrl(outpatientBaseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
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

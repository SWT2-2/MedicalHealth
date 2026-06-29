package com.neusoft.cloudclinic.prescription.infrastructure.outpatient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.prescription.dto.VisitCaseSnapshot;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class OutpatientServiceClient {

    private static final String CALLER_SERVICE = "prescription-service";
    private static final String TARGET_SERVICE = "outpatient-service";
    private final RestClient outpatientRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public OutpatientServiceClient(@Qualifier("outpatientRestClient") RestClient outpatientRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.outpatientRestClient = outpatientRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public VisitCaseSnapshot getVisitCase(Long visitCaseId) {
        String traceId = "prescription-validate-visit-" + visitCaseId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "outpatient.visit.read", traceId, null);
        JsonNode response = outpatientRestClient.get()
                .uri("/api/internal/outpatient/visit-cases/{visitCaseId}", visitCaseId)
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, traceId)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.get("data") == null || response.get("data").isNull()) {
            return null;
        }
        return objectMapper.convertValue(response.get("data"), VisitCaseSnapshot.class);
    }
}

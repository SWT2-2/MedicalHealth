package com.neusoft.cloudclinic.outpatient.infrastructure.medicalrecord;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.outpatient.domain.VisitCase;
import com.neusoft.cloudclinic.outpatient.dto.ApplyRegistrationPaidEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.UpdateArchiveReadinessRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class MedicalRecordArchiveReadinessClient {

    private static final Logger log = LoggerFactory.getLogger(MedicalRecordArchiveReadinessClient.class);
    private static final String CALLER_SERVICE = "outpatient-service";
    private static final String TARGET_SERVICE = "medical-record-service";
    private static final String SCOPE = "medical-record.archive-readiness.write";

    private final RestClient medicalRecordRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public MedicalRecordArchiveReadinessClient(
            @Qualifier("medicalRecordRestClient") RestClient medicalRecordRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.medicalRecordRestClient = medicalRecordRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void markRegistrationPaymentCompleted(VisitCase visitCase, ApplyRegistrationPaidEventRequest request) {
        if (visitCase == null || visitCase.getId() == null) {
            return;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceService", CALLER_SERVICE);
        snapshot.put("sourceEventId", request.eventId());
        snapshot.put("registrationId", visitCase.getRegistrationId());
        snapshot.put("chargeBillId", visitCase.getChargeBillId());
        snapshot.put("paymentRecordId", request.paymentRecordId());
        update(new UpdateArchiveReadinessRequest(visitCase.getId(), true, false,
                null, null, null, snapshot), request.traceId());
    }

    private void update(UpdateArchiveReadinessRequest request, String traceId) {
        String requestTraceId = traceId == null || traceId.isBlank()
                ? "outpatient-archive-readiness-" + request.visitCaseId() : traceId;
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                    SCOPE, requestTraceId, null);
            medicalRecordRestClient.post()
                    .uri("/api/internal/medical-record/archive-readiness")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, requestTraceId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Failed to sync registration payment archive readiness for visitCaseId={}",
                    request.visitCaseId(), ex);
        }
    }
}

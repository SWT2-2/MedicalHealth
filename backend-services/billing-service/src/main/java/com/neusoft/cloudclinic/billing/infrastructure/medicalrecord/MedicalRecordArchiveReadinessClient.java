package com.neusoft.cloudclinic.billing.infrastructure.medicalrecord;

import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.dto.UpdateArchiveReadinessRequest;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class MedicalRecordArchiveReadinessClient {

    private static final Logger log = LoggerFactory.getLogger(MedicalRecordArchiveReadinessClient.class);
    private static final String CALLER_SERVICE = "billing-service";
    private static final String TARGET_SERVICE = "medical-record-service";
    private static final String SCOPE = "medical-record.archive-readiness.write";

    private final RestClient restClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public MedicalRecordArchiveReadinessClient(RestClient.Builder restClientBuilder,
            ServiceTokenProvider serviceTokenProvider,
            @Value("${services.medical-record.base-url:http://127.0.0.1:8111}") String medicalRecordBaseUrl) {
        this.restClient = restClientBuilder.baseUrl(medicalRecordBaseUrl).build();
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void markPaymentCompleted(ChargeBill bill, Long paymentRecordId, String traceId) {
        updatePaymentCompleted(bill, true, paymentRecordId, traceId);
    }

    public void markPaymentPending(ChargeBill bill, String traceId) {
        updatePaymentCompleted(bill, false, null, traceId);
    }

    private void updatePaymentCompleted(ChargeBill bill, boolean paymentCompleted, Long paymentRecordId,
            String traceId) {
        if (bill.getVisitCaseId() == null) {
            return;
        }
        Map<String, Object> snapshot = snapshot(bill);
        if (paymentRecordId != null) {
            snapshot.put("paymentRecordId", paymentRecordId);
        }
        update(new UpdateArchiveReadinessRequest(bill.getVisitCaseId(), paymentCompleted,
                paymentCompleted ? false : null,
                null, null, null, snapshot), traceId);
    }

    public void markRefundInProgress(ChargeBill bill, String traceId) {
        updateRefunding(bill, true, traceId);
    }

    public void markRefundTerminal(ChargeBill bill, String traceId) {
        updateRefunding(bill, false, traceId);
    }

    private void updateRefunding(ChargeBill bill, boolean refundInProgress, String traceId) {
        if (bill.getVisitCaseId() == null) {
            return;
        }
        update(new UpdateArchiveReadinessRequest(bill.getVisitCaseId(), null, refundInProgress,
                null, null, null, snapshot(bill)), traceId);
    }

    private void update(UpdateArchiveReadinessRequest request, String traceId) {
        String requestTraceId = traceId == null || traceId.isBlank()
                ? "billing-archive-readiness-" + request.visitCaseId() : traceId;
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                    SCOPE, requestTraceId, null);
            restClient.post()
                    .uri("/api/internal/medical-record/archive-readiness")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, requestTraceId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Failed to sync archive readiness for visitCaseId={}", request.visitCaseId(), ex);
        }
    }

    private Map<String, Object> snapshot(ChargeBill bill) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceService", CALLER_SERVICE);
        snapshot.put("chargeBillId", bill.getId());
        snapshot.put("businessType", bill.getBusinessType().name());
        snapshot.put("businessId", bill.getBusinessId());
        snapshot.put("status", bill.getStatus().name());
        return snapshot;
    }
}

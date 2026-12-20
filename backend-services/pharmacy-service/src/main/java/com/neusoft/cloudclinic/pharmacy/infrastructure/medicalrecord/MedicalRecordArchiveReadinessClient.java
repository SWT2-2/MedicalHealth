package com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.dto.UpdateArchiveReadinessRequest;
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
    private static final String CALLER_SERVICE = "pharmacy-service";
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

    public void markDispenseCompleted(DispenseOrder order) {
        updateOrder(order, true);
    }

    public void markDispensePending(DispenseOrder order) {
        updateOrder(order, false);
    }

    private void updateOrder(DispenseOrder order, boolean completed) {
        if (order.getVisitCaseId() == null) {
            return;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceService", CALLER_SERVICE);
        snapshot.put("dispenseOrderId", order.getId());
        snapshot.put("prescriptionId", order.getPrescriptionId());
        snapshot.put("chargeBillId", order.getChargeBillId());
        snapshot.put("status", order.getStatus().name());
        update(new UpdateArchiveReadinessRequest(order.getVisitCaseId(), null, null,
                null, null, completed, snapshot));
    }

    private void update(UpdateArchiveReadinessRequest request) {
        String traceId = "pharmacy-archive-readiness-" + request.visitCaseId();
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SCOPE, traceId, null);
            restClient.post()
                    .uri("/api/internal/medical-record/archive-readiness")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Failed to sync archive readiness for visitCaseId={}", request.visitCaseId(), ex);
        }
    }
}

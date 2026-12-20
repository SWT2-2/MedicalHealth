package com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.dto.UpdateArchiveReadinessRequest;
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
    private static final String CALLER_SERVICE = "medical-tech-service";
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

    public void markMedicalTechResultCompleted(MedicalTechTask task) {
        updateTask(task, true);
    }

    public void markMedicalTechResultPending(MedicalTechTask task) {
        updateTask(task, false);
    }

    private void updateTask(MedicalTechTask task, boolean completed) {
        if (task.getVisitCaseId() == null) {
            return;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceService", CALLER_SERVICE);
        snapshot.put("medicalTechTaskId", task.getId());
        snapshot.put("taskType", task.getTaskType().name());
        snapshot.put("chargeBillId", task.getChargeBillId());
        snapshot.put("status", task.getStatus().name());
        update(new UpdateArchiveReadinessRequest(task.getVisitCaseId(), null, null,
                completed, null, null, snapshot));
    }

    private void update(UpdateArchiveReadinessRequest request) {
        String traceId = "medical-tech-archive-readiness-" + request.visitCaseId();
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

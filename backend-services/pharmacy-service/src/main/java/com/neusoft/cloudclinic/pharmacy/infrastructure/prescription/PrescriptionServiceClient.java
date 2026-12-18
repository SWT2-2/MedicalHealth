package com.neusoft.cloudclinic.pharmacy.infrastructure.prescription;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPharmacyReturnCompletedCommand;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PrescriptionServiceClient {

    private static final String CALLER_SERVICE = "pharmacy-service";
    private static final String TARGET_SERVICE = "prescription-service";
    private static final String APPLY_RETURN_COMPLETED_SCOPE = "prescription.pharmacy-return.apply-completed";

    private final RestClient prescriptionRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public PrescriptionServiceClient(@Qualifier("prescriptionRestClient") RestClient prescriptionRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.prescriptionRestClient = prescriptionRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void applyPharmacyReturnCompleted(ApplyPharmacyReturnCompletedCommand command) {
        String traceId = ServiceTokenProvider.resolveTraceId(command.traceId());
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                APPLY_RETURN_COMPLETED_SCOPE, traceId, null);
        try {
            prescriptionRestClient.post()
                    .uri("/api/internal/prescription/pharmacy-return-completed-events")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .header("Idempotency-Key", command.eventId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "prescription is unavailable for pharmacy return completion: " + ex.getMessage());
        }
    }
}

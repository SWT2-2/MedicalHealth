package com.neusoft.cloudclinic.prescription.infrastructure.pharmacy;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyPrescriptionPaidCommand;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PharmacyServiceClient {

    private static final String CALLER_SERVICE = "prescription-service";
    private static final String TARGET_SERVICE = "pharmacy-service";

    private final RestClient pharmacyRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public PharmacyServiceClient(@Qualifier("pharmacyRestClient") RestClient pharmacyRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.pharmacyRestClient = pharmacyRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public CancelDispenseOutcome cancelDispense(Long prescriptionId, String reason, Long refundRecordId,
            String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "pharmacy.dispense.cancel", effectiveTraceId, null);
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("reason", reason == null ? "" : reason);
        if (refundRecordId != null) {
            body.put("refundRecordId", refundRecordId);
        }
        try {
            com.fasterxml.jackson.databind.JsonNode response = pharmacyRestClient.post()
                    .uri("/api/internal/pharmacy/prescriptions/{prescriptionId}/cancel-dispense", prescriptionId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .header("Idempotency-Key", "prescription-refund-cancel-dispense:" + prescriptionId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(com.fasterxml.jackson.databind.JsonNode.class);
            com.fasterxml.jackson.databind.JsonNode data = response == null ? null : response.get("data");
            if (data == null || data.isNull()) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "pharmacy cancel-dispense returned an empty result");
            }
            return new CancelDispenseOutcome(
                    data.path("cancelled").asBoolean(false),
                    data.path("alreadyDispensed").asBoolean(false),
                    data.path("returnTaskCreated").asBoolean(false),
                    data.path("dispenseStatus").isNull() ? null : data.path("dispenseStatus").asText(),
                    data.path("message").isNull() ? null : data.path("message").asText());
        } catch (BusinessException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "pharmacy is unavailable for dispense cancellation");
        }
    }

    public record CancelDispenseOutcome(boolean cancelled, boolean alreadyDispensed, boolean returnTaskCreated,
            String dispenseStatus, String message) {
    }

    public void applyPrescriptionPaid(ApplyPharmacyPrescriptionPaidCommand command) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "pharmacy.prescription-paid.apply", command.traceId(), null);
        pharmacyRestClient.post()
                .uri("/api/internal/pharmacy/prescription-paid-events")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, command.traceId() == null ? "" : command.traceId())
                .header("Idempotency-Key", command.eventId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }
}

package com.neusoft.cloudclinic.registration.infrastructure.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.registration.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.RefundResponse;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundCommand;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

@Component
public class BillingServiceClient {

    private static final String CALLER_SERVICE = "registration-service";
    private static final String TARGET_SERVICE = "billing-service";
    private final RestClient billingRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public BillingServiceClient(@Qualifier("billingRestClient") RestClient billingRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.billingRestClient = billingRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public CreateChargeBillResult createRegistrationBill(CreateChargeBillCommand command, String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "billing.charge.create",
                traceId, null);
        try {
            JsonNode response = billingRestClient.post()
                    .uri("/api/internal/billing/charge-bills")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .header("Idempotency-Key", command.idempotencyKey())
                    .body(command)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                return new CreateChargeBillResult(null, "BILL_PENDING", false);
            }
            return objectMapper.convertValue(response.get("data"), CreateChargeBillResult.class);
        } catch (RestClientException e) {
            return new CreateChargeBillResult(null, "BILL_PENDING", false);
        }
    }

    public CancelChargeBillResult cancelUnpaidChargeBill(Long chargeBillId, String reason, String traceId) {
        String requestTraceId = traceId == null || traceId.isBlank()
                ? "registration-cancel-" + UUID.randomUUID()
                : traceId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "billing.charge.cancel",
                requestTraceId, null);
        JsonNode response = billingRestClient.post()
                .uri("/api/internal/billing/charge-bills/{chargeBillId}/cancel-unpaid", chargeBillId)
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, requestTraceId)
                .body(reason == null ? "" : reason)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.get("data") == null || response.get("data").isNull()) {
            return new CancelChargeBillResult(chargeBillId, "UNKNOWN", false);
        }
        return objectMapper.convertValue(response.get("data"), CancelChargeBillResult.class);
    }

    public RefundResponse applyRefund(Long chargeBillId, ApplyRefundCommand command, String traceId,
            String idempotencyKey) {
        String requestTraceId = traceId == null || traceId.isBlank()
                ? "registration-refund-" + UUID.randomUUID()
                : traceId;
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, "billing.refund.apply",
                requestTraceId, null);
        JsonNode response = billingRestClient.post()
                .uri("/api/internal/billing/charge-bills/{chargeBillId}/refunds", chargeBillId)
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, requestTraceId)
                .header("Idempotency-Key", idempotencyKey == null || idempotencyKey.isBlank()
                        ? "registration-refund-" + chargeBillId : idempotencyKey)
                .body(command)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.get("data") == null || response.get("data").isNull()) {
            return null;
        }
        return objectMapper.convertValue(response.get("data"), RefundResponse.class);
    }
}

package com.neusoft.cloudclinic.outpatient.infrastructure.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class CatalogServiceClient {

    private static final String CALLER_SERVICE = "outpatient-service";
    private static final String TARGET_SERVICE = "catalog-service";
    private static final String READ_SCOPE = "catalog.read";

    private final RestClient catalogRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public CatalogServiceClient(@Qualifier("catalogRestClient") RestClient catalogRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.catalogRestClient = catalogRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    /**
     * Resolves the authoritative name/type/price of a medical item. The client value is never used
     * for billing: a tampered request must not be able to lower the amount of a charge bill.
     */
    public MedicalItemSnapshot getMedicalItem(Long itemId, String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, READ_SCOPE,
                effectiveTraceId, null);
        try {
            JsonNode response = catalogRestClient.get()
                    .uri("/api/internal/catalog/medical-items/{itemId}", itemId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode data = response == null ? null : response.get("data");
            if (data == null || data.isNull()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "catalog medical item not found");
            }
            return objectMapper.convertValue(data, MedicalItemSnapshot.class);
        } catch (RestClientException ex) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "catalog medical item lookup failed");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MedicalItemSnapshot(Long id, String name, String itemType, BigDecimal price, String status) {
    }
}

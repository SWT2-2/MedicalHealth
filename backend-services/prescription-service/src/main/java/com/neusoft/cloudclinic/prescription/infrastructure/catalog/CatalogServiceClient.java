package com.neusoft.cloudclinic.prescription.infrastructure.catalog;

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

    private static final String CALLER_SERVICE = "prescription-service";
    private static final String TARGET_SERVICE = "catalog-service";

    private final RestClient catalogRestClient;
    private final ServiceTokenProvider serviceTokenProvider;
    private final ObjectMapper objectMapper;

    public CatalogServiceClient(@Qualifier("catalogRestClient") RestClient catalogRestClient,
            ServiceTokenProvider serviceTokenProvider, ObjectMapper objectMapper) {
        this.catalogRestClient = catalogRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
        this.objectMapper = objectMapper;
    }

    public MedicineSnapshot resolveMedicine(Long medicineId, String medicineName, String traceId) {
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "catalog.read", effectiveTraceId, null);
        try {
            JsonNode response = catalogRestClient.get()
                    .uri(uriBuilder -> {
                        uriBuilder.path("/api/internal/catalog/medicines/lookup");
                        if (medicineId != null) {
                            uriBuilder.queryParam("medicineId", medicineId);
                        } else {
                            uriBuilder.queryParam("name", medicineName == null ? "" : medicineName);
                        }
                        return uriBuilder.build();
                    })
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode data = response == null ? null : response.get("data");
            if (data == null || data.isNull()) {
                return null;
            }
            return new MedicineSnapshot(asLong(data.get("id")), text(data, "genericName"),
                    decimal(data.get("price")), text(data, "status"));
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "catalog medicine lookup failed");
        }
    }

    private Long asLong(JsonNode value) {
        return value == null || value.isNull() ? null : value.asLong();
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private BigDecimal decimal(JsonNode value) {
        return value == null || value.isNull() ? null : value.decimalValue();
    }

    public record MedicineSnapshot(Long id, String genericName, BigDecimal price, String status) {
    }
}

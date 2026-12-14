package com.neusoft.cloudclinic.registration.infrastructure.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleCommand;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class CatalogServiceClient {

    private static final String CALLER_SERVICE = "registration-service";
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

    public ReserveCatalogScheduleResult reserveSchedule(Long scheduleId, ReserveCatalogScheduleCommand command,
            String traceId) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "catalog.schedule.reserve", traceId, command.tenant());
        try {
            JsonNode response = catalogRestClient.post()
                    .uri("/api/internal/catalog/schedules/{scheduleId}/reserve", scheduleId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId == null ? "" : traceId)
                    .header("Idempotency-Key", "registration-schedule:"
                            + command.patientId() + ":" + scheduleId + ":" + traceId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.get("data") == null || response.get("data").isNull()) {
                throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "catalog reserve returned empty response");
            }
            return objectMapper.convertValue(response.get("data"), ReserveCatalogScheduleResult.class);
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "catalog reserve failed");
        }
    }

    public void releaseSchedule(Long scheduleId, Long patientId, Long registrationId, String traceId) {
        String effectiveTraceId = com.neusoft.cloudclinic.common.security.ServiceTokenProvider.resolveTraceId(traceId);
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "catalog.schedule.release", effectiveTraceId, null);
        try {
            catalogRestClient.post()
                    .uri("/api/internal/catalog/schedules/{scheduleId}/release", scheduleId)
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, effectiveTraceId)
                    .header("Idempotency-Key", "registration-release:" + registrationId
                            + ":schedule:" + scheduleId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(java.util.Map.of("patientId", patientId, "registrationId", registrationId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "catalog release failed");
        }
    }
}

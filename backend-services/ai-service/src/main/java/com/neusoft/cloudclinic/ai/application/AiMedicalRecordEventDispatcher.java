package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;

/**
 * Delivers AiStreamCompletedEvent to medical-record-service. Without this dispatcher the outbox row
 * is written but never leaves the AI service, so streamed medical-record drafts are never persisted.
 */
@Component
public class AiMedicalRecordEventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AiMedicalRecordEventDispatcher.class);
    private static final int MAX_RETRIES = 5;
    private static final String CALLER = "ai-service";
    private static final String TARGET = "medical-record-service";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final ServiceTokenProvider serviceTokenProvider;
    private final RestClient restClient;

    public AiMedicalRecordEventDispatcher(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper,
            ServiceTokenProvider serviceTokenProvider,
            RestClient.Builder restClientBuilder,
            @Value("${cloudclinic.medical-record.base-url:http://127.0.0.1:8111}") String medicalRecordBaseUrl) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.serviceTokenProvider = serviceTokenProvider;
        org.springframework.http.client.SimpleClientHttpRequestFactory requestFactory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(java.time.Duration.ofSeconds(3));
        requestFactory.setReadTimeout(java.time.Duration.ofSeconds(10));
        this.restClient = restClientBuilder.baseUrl(medicalRecordBaseUrl).requestFactory(requestFactory).build();
    }

    @Transactional
    public int dispatchNewEvents() {
        return dispatch(outboxEventRepository.findByStatus(OutboxStatus.NEW));
    }

    @Transactional
    public int retryDueFailedEvents() {
        return dispatch(outboxEventRepository.findByStatusAndNextRetryAtBefore(
                OutboxStatus.PARTIAL_FAILED, LocalDateTime.now().plusNanos(1)));
    }

    int dispatch(List<OutboxEvent> events) {
        int published = 0;
        for (OutboxEvent event : events) {
            EventRoute route;
            try {
                route = routeOf(event);
            } catch (RuntimeException parseFailure) {
                log.warn("Malformed AI outbox payload id={} type={}", event.getId(), event.getEventType(),
                        parseFailure);
                deadLetter(event);
                continue;
            }
            if (route == EventRoute.NO_CONSUMER) {
                // Known event type without a downstream consumer: terminate instead of rescanning.
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                continue;
            }
            if (route == EventRoute.INVALID) {
                // MEDICAL_RECORD_DRAFT without VISIT/numeric business id can never be accepted by the
                // consumer; retrying it forever would only churn the scheduler.
                log.warn("AI stream event has invalid medical-record business target id={}", event.getId());
                deadLetter(event);
                continue;
            }
            event.setStatus(OutboxStatus.PUBLISHING);
            try {
                dispatchEvent(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                published++;
            } catch (org.springframework.web.client.RestClientResponseException ex) {
                int status = ex.getStatusCode().value();
                boolean transientClientError = status == 408 || status == 409 || status == 425 || status == 429;
                if (ex.getStatusCode().is4xxClientError() && !transientClientError) {
                    log.warn("AI outbox event rejected by medical-record id={} status={}",
                            event.getId(), ex.getStatusCode().value(), ex);
                    deadLetter(event);
                } else {
                    retryLater(event, ex);
                }
            } catch (RuntimeException ex) {
                retryLater(event, ex);
            }
        }
        return published;
    }

    private void retryLater(OutboxEvent event, RuntimeException ex) {
        int retryCount = (event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1;
        event.setRetryCount(retryCount);
        log.warn("Failed to dispatch AI outbox event id={} type={} retry={}",
                event.getId(), event.getEventType(), retryCount, ex);
        if (retryCount >= MAX_RETRIES) {
            deadLetter(event);
            return;
        }
        event.setStatus(OutboxStatus.PARTIAL_FAILED);
        event.setNextRetryAt(LocalDateTime.now().plusMinutes(1));
    }

    private void deadLetter(OutboxEvent event) {
        event.setStatus(OutboxStatus.DEAD_LETTERED);
        event.setNextRetryAt(null);
    }

    private EventRoute routeOf(OutboxEvent event) {
        if (!"AiStreamCompletedEvent".equals(event.getEventType())) {
            return "PromptTemplatePublishedEvent".equals(event.getEventType())
                    ? EventRoute.NO_CONSUMER : EventRoute.INVALID;
        }
        JsonNode payload = readJson(event.getPayloadJson()).path("payload");
        String scene = text(payload, "scene");
        if (!"MEDICAL_RECORD_DRAFT".equals(scene)) {
            return EventRoute.NO_CONSUMER;
        }
        String businessType = text(payload, "businessType");
        String businessId = text(payload, "businessId");
        if (!"VISIT".equals(businessType) || businessId == null || businessId.isBlank()) {
            return EventRoute.INVALID;
        }
        try {
            Long.parseLong(businessId.trim());
        } catch (NumberFormatException ex) {
            return EventRoute.INVALID;
        }
        return EventRoute.DISPATCH;
    }

    private enum EventRoute {
        DISPATCH,
        NO_CONSUMER,
        INVALID
    }

    private void dispatchEvent(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("eventId", text(envelope, "eventId"));
        body.put("eventType", text(envelope, "eventType"));
        body.put("producer", text(envelope, "producer"));
        body.put("traceId", coalesce(text(envelope, "traceId"), text(payload, "traceId")));
        body.put("businessType", firstText(envelope, payload, "businessType"));
        body.put("businessId", firstText(envelope, payload, "businessId"));
        body.put("aggregateVersion", envelope.hasNonNull("aggregateVersion") ? envelope.get("aggregateVersion").asInt() : 0);
        body.put("idempotencyKey", firstText(envelope, payload, "idempotencyKey"));
        body.put("scene", text(payload, "scene"));
        body.put("aiRecordId", longValue(payload, "aiRecordId"));
        body.put("aiRecordNo", text(payload, "aiRecordNo"));
        body.put("streamSessionId", longValue(payload, "streamSessionId"));
        body.put("streamSessionNo", text(payload, "streamSessionNo"));
        body.put("patientId", longValue(payload, "patientId"));
        body.put("operatorStaffId", longValue(payload, "operatorStaffId"));
        body.put("finalText", text(payload, "finalText"));
        body.put("finalResult", payload.has("finalResult") && !payload.get("finalResult").isNull()
                ? objectMapper.convertValue(payload.get("finalResult"), Map.class) : Map.of());
        body.put("ragHit", payload.hasNonNull("ragHit") && payload.get("ragHit").asBoolean());
        body.put("aiDegraded", "DEGRADED".equalsIgnoreCase(text(payload, "status")));
        body.put("metadata", payload.has("metadata") && !payload.get("metadata").isNull()
                ? objectMapper.convertValue(payload.get("metadata"), Map.class) : Map.of());

        String rawTraceId = body.get("traceId") == null ? null : String.valueOf(body.get("traceId"));
        String traceId = ServiceTokenProvider.resolveTraceId(rawTraceId);
        body.put("traceId", traceId);
        String token = serviceTokenProvider.generateToken(CALLER, TARGET,
                "medical-record.draft.ai-final.write", traceId, null);
        restClient.post()
                .uri("/api/internal/medical-record/ai-stream-completed")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, traceId)
                .header("Idempotency-Key", String.valueOf(body.get("idempotencyKey")))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "ai outbox event parse failed");
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private String firstText(JsonNode envelope, JsonNode payload, String field) {
        String value = text(envelope, field);
        return value == null || value.isBlank() ? text(payload, field) : value;
    }

    private String coalesce(String first, String second) {
        return first == null || first.isBlank() ? second : first;
    }

    private Long longValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asLong();
    }
}

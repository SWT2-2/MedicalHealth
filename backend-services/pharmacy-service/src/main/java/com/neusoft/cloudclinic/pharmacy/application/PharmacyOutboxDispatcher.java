package com.neusoft.cloudclinic.pharmacy.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPharmacyReturnCompletedCommand;
import com.neusoft.cloudclinic.pharmacy.infrastructure.prescription.PrescriptionServiceClient;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PharmacyOutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PharmacyOutboxDispatcher.class);
    private static final String RETURN_COMPLETED_EVENT = "PharmacyReturnCompletedEvent";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final PrescriptionServiceClient prescriptionServiceClient;

    public PharmacyOutboxDispatcher(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper,
            PrescriptionServiceClient prescriptionServiceClient) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.prescriptionServiceClient = prescriptionServiceClient;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int dispatchNewEvents() {
        return dispatch(outboxEventRepository.findByStatus(OutboxStatus.NEW));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int retryDueFailedEvents() {
        return dispatch(outboxEventRepository.findByStatusAndNextRetryAtBefore(
                OutboxStatus.PARTIAL_FAILED, LocalDateTime.now().plusNanos(1)));
    }

    int dispatch(List<OutboxEvent> events) {
        int published = 0;
        for (OutboxEvent event : events) {
            if (!RETURN_COMPLETED_EVENT.equals(event.getEventType())) {
                // Only the return completion event has a downstream consumer; terminate the rest
                // so the progressive retry sweeper does not scan them forever.
                event.setStatus(OutboxStatus.SKIPPED);
                continue;
            }
            event.setStatus(OutboxStatus.PUBLISHING);
            try {
                dispatchPharmacyReturnCompleted(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                published++;
            } catch (RuntimeException ex) {
                event.setStatus(OutboxStatus.PARTIAL_FAILED);
                event.setRetryCount(event.getRetryCount() == null ? 1 : event.getRetryCount() + 1);
                event.setNextRetryAt(LocalDateTime.now().plusMinutes(1));
                log.warn("Failed to dispatch pharmacy outbox event id={} eventId={} eventType={} aggregateId={}",
                        event.getId(), event.getEventId(), event.getEventType(), event.getAggregateId(), ex);
            }
        }
        return published;
    }

    private void dispatchPharmacyReturnCompleted(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        String eventId = coalesce(text(envelope, "eventId"), event.getEventId());
        String traceId = coalesce(coalesce(text(envelope, "traceId"), text(payload, "traceId")), eventId);
        prescriptionServiceClient.applyPharmacyReturnCompleted(new ApplyPharmacyReturnCompletedCommand(
                eventId,
                longValue(payload, "prescriptionId"),
                longValue(payload, "patientId"),
                longValue(payload, "chargeBillId"),
                longValue(payload, "pharmacyReturnRecordId"),
                nullableLong(payload, "refundRecordId"),
                nullableLong(payload, "paymentRecordId"),
                dateTime(payload, "completedAt"),
                text(payload, "sourceEventId"),
                traceId));
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "pharmacy outbox event parse failed");
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private String coalesce(String first, String second) {
        return first == null || first.isBlank() ? second : first;
    }

    private Long longValue(JsonNode node, String field) {
        Long value = nullableLong(node, field);
        if (value == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "missing outbox payload field: " + field);
        }
        return value;
    }

    private Long nullableLong(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.asLong();
        }
        try {
            return Long.valueOf(value.asText());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "invalid outbox payload field: " + field);
        }
    }

    private LocalDateTime dateTime(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : LocalDateTime.parse(value);
    }
}

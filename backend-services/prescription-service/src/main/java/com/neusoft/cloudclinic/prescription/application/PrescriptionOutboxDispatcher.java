package com.neusoft.cloudclinic.prescription.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyDispenseItemCommand;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyPrescriptionPaidCommand;
import com.neusoft.cloudclinic.prescription.infrastructure.pharmacy.PharmacyServiceClient;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrescriptionOutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionOutboxDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final PharmacyServiceClient pharmacyServiceClient;

    public PrescriptionOutboxDispatcher(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper,
            PharmacyServiceClient pharmacyServiceClient) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.pharmacyServiceClient = pharmacyServiceClient;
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
            if (!"PrescriptionPaidEvent".equals(event.getEventType())) {
                continue;
            }
            event.setStatus(OutboxStatus.PUBLISHING);
            try {
                dispatchPrescriptionPaid(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                published++;
            } catch (RuntimeException ex) {
                event.setStatus(OutboxStatus.PARTIAL_FAILED);
                event.setRetryCount(event.getRetryCount() == null ? 1 : event.getRetryCount() + 1);
                event.setNextRetryAt(LocalDateTime.now().plusMinutes(1));
                log.warn("Failed to dispatch prescription outbox event id={} eventId={} eventType={} aggregateId={}",
                        event.getId(), event.getEventId(), event.getEventType(), event.getAggregateId(), ex);
            }
        }
        return published;
    }

    private void dispatchPrescriptionPaid(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        pharmacyServiceClient.applyPrescriptionPaid(new ApplyPharmacyPrescriptionPaidCommand(
                text(envelope, "eventId"),
                longValue(payload, "prescriptionId"),
                text(payload, "prescriptionNo"),
                nullableLong(payload, "medicalOrderId"),
                longValue(payload, "visitCaseId"),
                nullableLong(payload, "registrationId"),
                longValue(payload, "patientId"),
                nullableLong(payload, "doctorStaffId"),
                nullableLong(payload, "departmentId"),
                nullableLong(payload, "chargeBillId"),
                nullableLong(payload, "paymentRecordId"),
                decimalValue(payload, "paidAmount"),
                dateTime(payload, "paidAt"),
                items(payload.path("items")),
                coalesce(text(envelope, "traceId"), text(payload, "traceId"))));
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "prescription outbox event parse failed");
        }
    }

    private List<ApplyPharmacyDispenseItemCommand> items(JsonNode itemsNode) {
        List<ApplyPharmacyDispenseItemCommand> items = new ArrayList<>();
        if (itemsNode == null || !itemsNode.isArray()) {
            return items;
        }
        for (JsonNode item : itemsNode) {
            items.add(new ApplyPharmacyDispenseItemCommand(nullableLong(item, "drugId"),
                    text(item, "drugName"), text(item, "dosage"), text(item, "usageMethod"),
                    text(item, "frequency"), intValue(item, "durationDays"), intValue(item, "quantity"),
                    decimalValue(item, "unitPrice"), decimalValue(item, "amount"), text(item, "remarks")));
        }
        return items;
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

    private Integer intValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.isNumber() ? value.asInt() : Integer.valueOf(value.asText());
    }

    private BigDecimal decimalValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.isNumber() ? value.decimalValue() : new BigDecimal(value.asText());
    }

    private LocalDateTime dateTime(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : LocalDateTime.parse(value);
    }
}

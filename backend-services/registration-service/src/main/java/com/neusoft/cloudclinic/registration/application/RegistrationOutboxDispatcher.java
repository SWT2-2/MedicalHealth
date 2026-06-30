package com.neusoft.cloudclinic.registration.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.registration.dto.ApplyOutpatientQueueChangedCommand;
import com.neusoft.cloudclinic.registration.dto.ApplyOutpatientRegistrationPaidCommand;
import com.neusoft.cloudclinic.registration.infrastructure.outpatient.OutpatientServiceClient;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationOutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(RegistrationOutboxDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final OutpatientServiceClient outpatientServiceClient;
    private final NotificationPublishClient notificationPublishClient;

    public RegistrationOutboxDispatcher(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper,
            OutpatientServiceClient outpatientServiceClient, NotificationPublishClient notificationPublishClient) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.outpatientServiceClient = outpatientServiceClient;
        this.notificationPublishClient = notificationPublishClient;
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
            if (!"RegistrationPaidEvent".equals(event.getEventType())
                    && !"QueueChangedEvent".equals(event.getEventType())) {
                continue;
            }
            event.setStatus(OutboxStatus.PUBLISHING);
            try {
                dispatchEvent(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                published++;
            } catch (RuntimeException ex) {
                event.setStatus(OutboxStatus.PARTIAL_FAILED);
                event.setRetryCount(event.getRetryCount() == null ? 1 : event.getRetryCount() + 1);
                event.setNextRetryAt(LocalDateTime.now().plusMinutes(1));
            }
        }
        return published;
    }

    private void dispatchEvent(OutboxEvent event) {
        if ("RegistrationPaidEvent".equals(event.getEventType())) {
            dispatchRegistrationPaid(event);
            return;
        }
        if ("QueueChangedEvent".equals(event.getEventType())) {
            dispatchQueueChanged(event);
        }
    }

    private void dispatchRegistrationPaid(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        outpatientServiceClient.applyRegistrationPaid(new ApplyOutpatientRegistrationPaidCommand(
                text(envelope, "eventId"),
                longValue(payload, "registrationId"),
                longValue(payload, "patientId"),
                longValue(payload, "departmentId"),
                text(payload, "departmentName"),
                longValue(payload, "doctorProfileId"),
                nullableLong(payload, "doctorStaffId"),
                text(payload, "doctorName"),
                LocalDate.parse(text(payload, "appointmentDate")),
                nullableLong(payload, "chargeBillId"),
                nullableLong(payload, "paymentRecordId"),
                nullableLong(payload, "queueTicketId"),
                text(payload, "sourcePaymentEventId"),
                coalesce(text(envelope, "traceId"), text(payload, "traceId"))));
    }

    private void dispatchQueueChanged(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        String eventId = text(envelope, "eventId");
        String traceId = coalesce(text(envelope, "traceId"), eventId);
        outpatientServiceClient.applyQueueChanged(new ApplyOutpatientQueueChangedCommand(
                eventId,
                longValue(payload, "registrationId"),
                longValue(payload, "queueTicketId"),
                text(payload, "status"),
                text(payload, "reason"),
                traceId));
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    eventId,
                    "QueueChangedEvent",
                    null,
                    null,
                    "registration-service",
                    "QUEUE_CHANGED",
                    null,
                    null,
                    "DOCTOR",
                    nullableLong(payload, "departmentId"),
                    null,
                    "候诊队列已更新",
                    "队列号 " + text(payload, "queueNo") + " 状态变更为 " + text(payload, "status"),
                    "INFO",
                    "QUEUE",
                    String.valueOf(longValue(payload, "queueTicketId")),
                    "queue-changed:" + eventId), traceId, "notification:queue:" + eventId);
        } catch (RuntimeException ex) {
            log.warn("Queue notification publish failed, marking queue outbox as published eventId={} queueTicketId={}",
                    eventId, nullableLong(payload, "queueTicketId"), ex);
        }
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "registration outbox event parse failed");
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
}

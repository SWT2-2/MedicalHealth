package com.neusoft.cloudclinic.billing.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.billing.dto.ApplyMedicalTechPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyMedicalTechRefundTerminalCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyPharmacyRefundTerminalCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyPrescriptionPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyPrescriptionRefundTerminalCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyRegistrationPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyRegistrationRefundTerminalCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyTreatmentPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyTreatmentRefundTerminalCommand;
import com.neusoft.cloudclinic.billing.infrastructure.medicaltech.MedicalTechServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.pharmacy.PharmacyServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.prescription.PrescriptionServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.registration.RegistrationServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.treatment.TreatmentServiceClient;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BillingOutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(BillingOutboxDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final RegistrationServiceClient registrationServiceClient;
    private final MedicalTechServiceClient medicalTechServiceClient;
    private final TreatmentServiceClient treatmentServiceClient;
    private final PrescriptionServiceClient prescriptionServiceClient;
    private final PharmacyServiceClient pharmacyServiceClient;
    private final NotificationPublishClient notificationPublishClient;

    public BillingOutboxDispatcher(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper,
            RegistrationServiceClient registrationServiceClient, MedicalTechServiceClient medicalTechServiceClient,
            TreatmentServiceClient treatmentServiceClient, PrescriptionServiceClient prescriptionServiceClient,
            PharmacyServiceClient pharmacyServiceClient, NotificationPublishClient notificationPublishClient) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.registrationServiceClient = registrationServiceClient;
        this.medicalTechServiceClient = medicalTechServiceClient;
        this.treatmentServiceClient = treatmentServiceClient;
        this.prescriptionServiceClient = prescriptionServiceClient;
        this.pharmacyServiceClient = pharmacyServiceClient;
        this.notificationPublishClient = notificationPublishClient;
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
            if (!supports(event)) {
                continue;
            }
            event.setStatus(OutboxStatus.PUBLISHING);
            try {
                dispatchEvent(event);
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(LocalDateTime.now());
                published++;
            } catch (RuntimeException ex) {
                log.warn("Failed to dispatch billing outbox event type={} id={} aggregateId={}",
                        event.getEventType(), event.getEventId(), event.getAggregateId(), ex);
                event.setStatus(OutboxStatus.PARTIAL_FAILED);
                event.setRetryCount(event.getRetryCount() == null ? 1 : event.getRetryCount() + 1);
                event.setNextRetryAt(LocalDateTime.now().plusMinutes(1));
            }
        }
        return published;
    }

    private boolean supports(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        String businessType = text(envelope.path("payload"), "businessType");
        if ("PaymentSucceededEvent".equals(event.getEventType())) {
            return switch (businessType) {
                case "REGISTRATION", "EXAMINATION", "LAB_TEST", "TREATMENT", "PRESCRIPTION" -> true;
                default -> false;
            };
        }
        if (isRefundTerminal(event.getEventType())) {
            return switch (businessType) {
                case "REGISTRATION", "EXAMINATION", "LAB_TEST", "TREATMENT", "PRESCRIPTION", "PHARMACY_RETURN" -> true;
                default -> false;
            };
        }
        return false;
    }

    private void dispatchEvent(OutboxEvent event) {
        if ("PaymentSucceededEvent".equals(event.getEventType())) {
            dispatchPaymentSucceeded(event);
            return;
        }
        if (isRefundTerminal(event.getEventType())) {
            dispatchRefundTerminal(event);
        }
    }

    private void dispatchPaymentSucceeded(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        String businessType = text(payload, "businessType");
        String eventId = text(envelope, "eventId");
        String traceId = coalesce(text(envelope, "traceId"), text(payload, "traceId"));
        publishPaymentNotificationBestEffort(payload, eventId, traceId);
        if ("REGISTRATION".equals(businessType)) {
            dispatchRegistrationPaymentSucceeded(payload, eventId, traceId);
            return;
        }
        if ("EXAMINATION".equals(businessType) || "LAB_TEST".equals(businessType)) {
            medicalTechServiceClient.applyPaymentSucceeded(new ApplyMedicalTechPaymentSucceededCommand(
                    eventId,
                    longValue(payload, "paymentRecordId"),
                    longValue(payload, "chargeBillId"),
                    businessType,
                    longValue(payload, "businessId"),
                    longValue(payload, "patientId"),
                    nullableLong(payload, "medicalOrderId"),
                    nullableLong(payload, "visitCaseId"),
                    nullableLong(payload, "registrationId"),
                    nullableLong(payload, "itemId"),
                    text(payload, "itemName"),
                    nullableLong(payload, "doctorStaffId"),
                    nullableLong(payload, "doctorProfileId"),
                    nullableLong(payload, "departmentId"),
                    text(payload, "departmentName"),
                    decimalValue(payload, "amount"),
                    dateTime(payload, "paidAt"),
                    traceId));
            return;
        }
        if ("TREATMENT".equals(businessType)) {
            treatmentServiceClient.applyPaymentSucceeded(new ApplyTreatmentPaymentSucceededCommand(
                    eventId,
                    longValue(payload, "paymentRecordId"),
                    longValue(payload, "chargeBillId"),
                    businessType,
                    longValue(payload, "businessId"),
                    longValue(payload, "patientId"),
                    nullableLong(payload, "medicalOrderId"),
                    nullableLong(payload, "visitCaseId"),
                    nullableLong(payload, "registrationId"),
                    nullableLong(payload, "itemId"),
                    text(payload, "itemName"),
                    nullableLong(payload, "doctorStaffId"),
                    nullableLong(payload, "doctorProfileId"),
                    nullableLong(payload, "departmentId"),
                    text(payload, "departmentName"),
                    decimalValue(payload, "amount"),
                    dateTime(payload, "paidAt"),
                    traceId));
            return;
        }
        if ("PRESCRIPTION".equals(businessType)) {
            prescriptionServiceClient.applyPaymentSucceeded(new ApplyPrescriptionPaymentSucceededCommand(
                    eventId,
                    longValue(payload, "paymentRecordId"),
                    longValue(payload, "chargeBillId"),
                    businessType,
                    longValue(payload, "businessId"),
                    longValue(payload, "patientId"),
                    decimalValue(payload, "amount"),
                    dateTime(payload, "paidAt"),
                    traceId));
        }
    }

    private void publishPaymentNotification(JsonNode payload, String eventId, String traceId) {
        String businessType = text(payload, "businessType");
        Long patientId = nullableLong(payload, "patientId");
        Long visitCaseId = nullableLong(payload, "visitCaseId");
        String itemName = coalesce(text(payload, "itemName"), "门诊费用");
        notificationPublishClient.publish(new NotificationRequestedEventRequest(
                eventId,
                "PaymentSucceededEvent",
                null,
                null,
                "billing-service",
                "PAYMENT_STATUS_CHANGED",
                null,
                patientId,
                null,
                "PATIENT",
                nullableLong(payload, "departmentId"),
                visitCaseId,
                "收费状态已更新",
                businessType + " 已完成模拟支付：" + itemName,
                "INFO",
                businessType,
                String.valueOf(longValue(payload, "businessId")),
                "payment-status:" + eventId), traceId, "notification:payment:" + eventId);
    }

    private void publishPaymentNotificationBestEffort(JsonNode payload, String eventId, String traceId) {
        try {
            publishPaymentNotification(payload, eventId, traceId);
        } catch (RuntimeException ex) {
            log.warn("Payment notification publish failed, continuing core billing dispatch eventId={} businessType={}",
                    eventId, text(payload, "businessType"), ex);
        }
    }

    private void dispatchRefundTerminal(OutboxEvent event) {
        JsonNode envelope = readJson(event.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        String businessType = text(payload, "businessType");
        String eventId = text(envelope, "eventId");
        String traceId = coalesce(coalesce(text(envelope, "traceId"), text(payload, "traceId")), eventId);
        String sourceService = coalesce(text(payload, "sourceService"), text(envelope, "producer"));
        String sourceEventId = coalesce(text(payload, "sourceEventId"), eventId);
        if ("REGISTRATION".equals(businessType)) {
            registrationServiceClient.applyRefundTerminal(new ApplyRegistrationRefundTerminalCommand(
                    eventId, event.getEventType(), refundId(payload), longValue(payload, "chargeBillId"),
                    nullableLong(payload, "paymentRecordId"), businessType, longValue(payload, "businessId"),
                    longValue(payload, "patientId"), decimalValue(payload, "amount"), text(payload, "status"),
                    sourceService, sourceEventId, traceId));
            return;
        }
        if ("EXAMINATION".equals(businessType) || "LAB_TEST".equals(businessType)) {
            medicalTechServiceClient.applyRefundTerminal(new ApplyMedicalTechRefundTerminalCommand(
                    eventId, event.getEventType(), refundId(payload), longValue(payload, "chargeBillId"),
                    nullableLong(payload, "paymentRecordId"), businessType, longValue(payload, "businessId"),
                    longValue(payload, "patientId"), decimalValue(payload, "amount"), text(payload, "status"),
                    sourceService, sourceEventId, traceId));
            return;
        }
        if ("TREATMENT".equals(businessType)) {
            treatmentServiceClient.applyRefundTerminal(new ApplyTreatmentRefundTerminalCommand(
                    eventId, event.getEventType(), refundId(payload), longValue(payload, "chargeBillId"),
                    nullableLong(payload, "paymentRecordId"), businessType, longValue(payload, "businessId"),
                    longValue(payload, "patientId"), decimalValue(payload, "amount"), text(payload, "status"),
                    sourceService, sourceEventId, traceId));
            return;
        }
        if ("PRESCRIPTION".equals(businessType)) {
            prescriptionServiceClient.applyRefundTerminal(new ApplyPrescriptionRefundTerminalCommand(
                    eventId, event.getEventType(), refundId(payload), longValue(payload, "chargeBillId"),
                    nullableLong(payload, "paymentRecordId"), businessType, longValue(payload, "businessId"),
                    longValue(payload, "patientId"), decimalValue(payload, "amount"), text(payload, "status"),
                    sourceService, sourceEventId, traceId));
            return;
        }
        if ("PHARMACY_RETURN".equals(businessType)) {
            pharmacyServiceClient.applyRefundTerminal(new ApplyPharmacyRefundTerminalCommand(
                    eventId, event.getEventType(), refundId(payload), longValue(payload, "chargeBillId"),
                    nullableLong(payload, "paymentRecordId"), businessType, longValue(payload, "businessId"),
                    longValue(payload, "patientId"), decimalValue(payload, "amount"), text(payload, "status"),
                    sourceService, sourceEventId, traceId));
        }
    }

    private void dispatchRegistrationPaymentSucceeded(JsonNode payload, String eventId, String traceId) {
        registrationServiceClient.applyPaymentSucceeded(new ApplyRegistrationPaymentSucceededCommand(
                eventId,
                longValue(payload, "businessId"),
                longValue(payload, "chargeBillId"),
                longValue(payload, "paymentRecordId"),
                traceId));
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "billing outbox event parse failed");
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

    private Long refundId(JsonNode node) {
        Long value = nullableLong(node, "refundId");
        if (value == null) {
            value = nullableLong(node, "refundRecordId");
        }
        if (value == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "missing outbox payload field: refundId");
        }
        return value;
    }

    private boolean isRefundTerminal(String eventType) {
        return "RefundSucceededEvent".equals(eventType)
                || "RefundRejectedEvent".equals(eventType)
                || "RefundFailedEvent".equals(eventType)
                || "RefundManuallyClosedEvent".equals(eventType);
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

    private BigDecimal decimalValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.decimalValue();
        }
        try {
            return new BigDecimal(value.asText());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "invalid outbox payload field: " + field);
        }
    }

    private LocalDateTime dateTime(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : LocalDateTime.parse(value);
    }
}

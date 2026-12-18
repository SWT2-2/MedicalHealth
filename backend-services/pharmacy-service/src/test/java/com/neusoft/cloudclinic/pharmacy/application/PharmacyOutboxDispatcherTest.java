package com.neusoft.cloudclinic.pharmacy.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PharmacyOutboxDispatcherTest {

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
    private final PrescriptionServiceClient prescriptionServiceClient = mock(PrescriptionServiceClient.class);
    private final PharmacyOutboxDispatcher dispatcher = new PharmacyOutboxDispatcher(
            outboxEventRepository, new ObjectMapper().findAndRegisterModules(), prescriptionServiceClient);

    @Test
    void dispatchNewEventsSendsReturnCompletedEventAndMarksPublished() {
        OutboxEvent event = returnCompletedEvent("evt-return-1");
        when(outboxEventRepository.findByStatus(OutboxStatus.NEW)).thenReturn(List.of(event));

        int published = dispatcher.dispatchNewEvents();

        assertThat(published).isEqualTo(1);
        ArgumentCaptor<ApplyPharmacyReturnCompletedCommand> captor =
                ArgumentCaptor.forClass(ApplyPharmacyReturnCompletedCommand.class);
        verify(prescriptionServiceClient).applyPharmacyReturnCompleted(captor.capture());
        ApplyPharmacyReturnCompletedCommand command = captor.getValue();
        assertThat(command.eventId()).isEqualTo("evt-return-1");
        assertThat(command.prescriptionId()).isEqualTo(10L);
        assertThat(command.patientId()).isEqualTo(7L);
        assertThat(command.chargeBillId()).isEqualTo(111L);
        assertThat(command.returnRecordId()).isEqualTo(501L);
        assertThat(command.refundRecordId()).isEqualTo(701L);
        assertThat(command.paymentRecordId()).isEqualTo(601L);
        assertThat(command.completedAt()).isEqualTo(LocalDateTime.parse("2026-12-18T00:05:30"));
        assertThat(command.sourceEventId()).isEqualTo("refund-evt-1");
        assertThat(command.traceId()).isEqualTo("trace-evt-return-1");
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();
        assertThat(event.getRetryCount()).isZero();
    }

    @Test
    void dispatchNewEventsMarksPartialFailedAndSchedulesRetryWhenDownstreamThrows() {
        OutboxEvent event = returnCompletedEvent("evt-return-fail");
        when(outboxEventRepository.findByStatus(OutboxStatus.NEW)).thenReturn(List.of(event));
        doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "prescription is unavailable"))
                .when(prescriptionServiceClient).applyPharmacyReturnCompleted(any());

        int published = dispatcher.dispatchNewEvents();

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PARTIAL_FAILED);
        assertThat(event.getRetryCount()).isEqualTo(1);
        assertThat(event.getNextRetryAt()).isNotNull();
        assertThat(event.getPublishedAt()).isNull();
    }

    @Test
    void retryDueFailedEventsRepublishesEventAfterDownstreamRecovers() {
        OutboxEvent event = returnCompletedEvent("evt-return-retry");
        event.setStatus(OutboxStatus.PARTIAL_FAILED);
        event.setRetryCount(1);
        when(outboxEventRepository.findByStatusAndNextRetryAtBefore(
                eq(OutboxStatus.PARTIAL_FAILED), any(LocalDateTime.class))).thenReturn(List.of(event));

        int retried = dispatcher.retryDueFailedEvents();

        assertThat(retried).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();
        verify(prescriptionServiceClient).applyPharmacyReturnCompleted(any());
    }

    @Test
    void dispatchNewEventsSkipsEventsWithoutDownstreamConsumer() {
        OutboxEvent event = outboxEvent("evt-dispense", "DispenseCompletedEvent",
                """
                {
                  "eventId": "evt-dispense",
                  "eventType": "DispenseCompletedEvent",
                  "payload": {"dispenseOrderId": 301, "prescriptionId": 10, "patientId": 7}
                }
                """);
        when(outboxEventRepository.findByStatus(OutboxStatus.NEW)).thenReturn(List.of(event));

        int published = dispatcher.dispatchNewEvents();

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.SKIPPED);
        verifyNoInteractions(prescriptionServiceClient);
    }

    private OutboxEvent returnCompletedEvent(String eventId) {
        String payloadJson = """
                {
                  "eventId": "%s",
                  "eventType": "PharmacyReturnCompletedEvent",
                  "traceId": "trace-%s",
                  "payload": {
                    "pharmacyReturnRecordId": 501,
                    "returnNo": "PR202612180001",
                    "dispenseOrderId": 301,
                    "prescriptionId": 10,
                    "patientId": 7,
                    "chargeBillId": 111,
                    "paymentRecordId": 601,
                    "refundRecordId": 701,
                    "status": "RETURNED",
                    "reason": "Patient returned medicine",
                    "completedAt": "2026-12-18T00:05:30",
                    "sourceEventId": "refund-evt-1"
                  }
                }
                """.formatted(eventId, eventId);
        return outboxEvent(eventId, "PharmacyReturnCompletedEvent", payloadJson);
    }

    private OutboxEvent outboxEvent(String eventId, String eventType, String payloadJson) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setEventVersion(1);
        event.setTopic("cloudclinic.pharmacy");
        event.setRoutingKey("pharmacy.return.completed.v1");
        event.setAggregateType("PharmacyReturnRecord");
        event.setAggregateId("501");
        event.setAggregateVersion(1);
        event.setPayloadJson(payloadJson);
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        return event;
    }
}

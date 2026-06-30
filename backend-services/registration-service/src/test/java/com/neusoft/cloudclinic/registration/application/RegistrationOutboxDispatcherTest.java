package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.registration.dto.ApplyOutpatientQueueChangedCommand;
import com.neusoft.cloudclinic.registration.infrastructure.outpatient.OutpatientServiceClient;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistrationOutboxDispatcherTest {

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);
    private final RegistrationOutboxDispatcher dispatcher = new RegistrationOutboxDispatcher(
            outboxEventRepository,
            new ObjectMapper(),
            outpatientServiceClient,
            notificationPublishClient);

    @Test
    void queueNotificationFailureDoesNotPoisonQueueChangedOutboxEvent() {
        when(notificationPublishClient.publish(any(NotificationRequestedEventRequest.class), anyString(), anyString()))
                .thenThrow(new IllegalStateException("notification down"));
        OutboxEvent event = queueChangedEvent("""
                {
                  "eventId": "queue-event-1",
                  "traceId": "trace-queue",
                  "payload": {
                    "registrationId": 10,
                    "queueTicketId": 222,
                    "queueNo": "A001",
                    "status": "CALLED",
                    "departmentId": 30
                  }
                }
                """);

        int published = dispatcher.dispatch(java.util.List.of(event));

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getRetryCount()).isEqualTo(0);
        verify(outpatientServiceClient).applyQueueChanged(any(ApplyOutpatientQueueChangedCommand.class));
    }

    @Test
    void retryDueFailedEventsDispatchesPartialFailedQueueEvents() {
        OutboxEvent event = queueChangedEvent("""
                {
                  "eventId": "queue-event-1",
                  "traceId": "trace-queue",
                  "payload": {
                    "registrationId": 10,
                    "queueTicketId": 222,
                    "queueNo": "A001",
                    "status": "CALLED",
                    "departmentId": 30
                  }
                }
                """);
        event.setStatus(OutboxStatus.PARTIAL_FAILED);
        event.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        when(outboxEventRepository.findByStatusAndNextRetryAtBefore(
                org.mockito.ArgumentMatchers.eq(OutboxStatus.PARTIAL_FAILED),
                any(LocalDateTime.class))).thenReturn(List.of(event));

        int published = dispatcher.retryDueFailedEvents();

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
    }

    private OutboxEvent queueChangedEvent(String payloadJson) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId("queue-event-1");
        event.setEventType("QueueChangedEvent");
        event.setEventVersion(1);
        event.setTopic("cloudclinic.registration");
        event.setRoutingKey("registration.queue.changed");
        event.setAggregateType("QUEUE");
        event.setAggregateId("222");
        event.setAggregateVersion(1);
        event.setPayloadJson(payloadJson);
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        return event;
    }
}

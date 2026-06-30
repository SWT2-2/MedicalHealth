package com.neusoft.cloudclinic.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.billing.dto.ApplyRegistrationPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.infrastructure.medicaltech.MedicalTechServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.pharmacy.PharmacyServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.prescription.PrescriptionServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.registration.RegistrationServiceClient;
import com.neusoft.cloudclinic.billing.infrastructure.treatment.TreatmentServiceClient;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BillingOutboxDispatcherTest {

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
    private final RegistrationServiceClient registrationServiceClient = mock(RegistrationServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final BillingOutboxDispatcher dispatcher = new BillingOutboxDispatcher(
            outboxEventRepository,
            new ObjectMapper(),
            registrationServiceClient,
            mock(MedicalTechServiceClient.class),
            mock(TreatmentServiceClient.class),
            mock(PrescriptionServiceClient.class),
            mock(PharmacyServiceClient.class),
            notificationPublishClient);

    @Test
    void paymentNotificationFailureDoesNotBlockRegistrationPaymentDispatch() {
        when(notificationPublishClient.publish(any(NotificationRequestedEventRequest.class), anyString(), anyString()))
                .thenThrow(new IllegalStateException("notification down"));
        OutboxEvent event = outboxEvent("""
                {
                  "eventId": "pay-event-1",
                  "traceId": "trace-1",
                  "payload": {
                    "businessType": "REGISTRATION",
                    "businessId": 123,
                    "chargeBillId": 456,
                    "paymentRecordId": 789,
                    "patientId": 1001,
                    "itemName": "挂号费"
                  }
                }
                """);

        int published = dispatcher.dispatch(java.util.List.of(event));

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        ArgumentCaptor<ApplyRegistrationPaymentSucceededCommand> command =
                ArgumentCaptor.forClass(ApplyRegistrationPaymentSucceededCommand.class);
        verify(registrationServiceClient).applyPaymentSucceeded(command.capture());
        assertThat(command.getValue().registrationId()).isEqualTo(123L);
        assertThat(command.getValue().chargeBillId()).isEqualTo(456L);
        assertThat(command.getValue().paymentRecordId()).isEqualTo(789L);
    }

    @Test
    void retryDueFailedEventsDispatchesPartialFailedEvents() {
        OutboxEvent event = outboxEvent("""
                {
                  "eventId": "pay-event-1",
                  "traceId": "trace-1",
                  "payload": {
                    "businessType": "REGISTRATION",
                    "businessId": 123,
                    "chargeBillId": 456,
                    "paymentRecordId": 789,
                    "patientId": 1001,
                    "itemName": "挂号费"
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
        verify(registrationServiceClient).applyPaymentSucceeded(any(ApplyRegistrationPaymentSucceededCommand.class));
    }

    private OutboxEvent outboxEvent(String payloadJson) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId("pay-event-1");
        event.setEventType("PaymentSucceededEvent");
        event.setEventVersion(1);
        event.setTopic("cloudclinic.billing");
        event.setRoutingKey("billing.payment.succeeded");
        event.setAggregateType("PAYMENT");
        event.setAggregateId("789");
        event.setAggregateVersion(1);
        event.setPayloadJson(payloadJson);
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        return event;
    }
}

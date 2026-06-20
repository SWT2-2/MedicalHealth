package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.registration.RegistrationServiceApplication;
import com.neusoft.cloudclinic.registration.infrastructure.outpatient.OutpatientServiceClient;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@SpringBootTest(classes = RegistrationServiceApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:registration-outbox-dispatcher-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none"
})
class RegistrationOutboxDispatcherTest {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void dispatchesRegistrationPaidEventFromRealOutboxRow() {
        RestClient.Builder builder = restClientBuilder("http://outpatient-service:8107");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RegistrationOutboxDispatcher dispatcher = new RegistrationOutboxDispatcher(outboxEventRepository,
                objectMapper, new OutpatientServiceClient(builder.build(), provider()),
                mock(NotificationPublishClient.class));
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("RegistrationPaidEvent", """
                {"eventId":"registration-paid-event-1","eventType":"RegistrationPaidEvent","traceId":"trace-17","payload":{"registrationId":11,"patientId":501,"departmentId":12,"departmentName":"全科门诊","doctorProfileId":21,"doctorStaffId":301,"doctorName":"医生A","appointmentDate":"2026-06-17","chargeBillId":701,"paymentRecordId":801,"queueTicketId":901,"sourcePaymentEventId":"payment-event-1"}}
                """));

        server.expect(once(), requestTo(
                        "http://outpatient-service:8107/api/internal/outpatient/registration-paid-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-17"))
                .andExpect(header("Idempotency-Key", "registration-paid-event-1"))
                .andExpect(jsonPath("$.eventId").value("registration-paid-event-1"))
                .andExpect(jsonPath("$.registrationId").value(11))
                .andExpect(jsonPath("$.patientId").value(501))
                .andExpect(jsonPath("$.departmentId").value(12))
                .andExpect(jsonPath("$.departmentName").value("全科门诊"))
                .andExpect(jsonPath("$.doctorProfileId").value(21))
                .andExpect(jsonPath("$.doctorStaffId").value(301))
                .andExpect(jsonPath("$.doctorName").value("医生A"))
                .andExpect(jsonPath("$.appointmentDate").value("2026-06-17"))
                .andExpect(jsonPath("$.chargeBillId").value(701))
                .andExpect(jsonPath("$.paymentRecordId").value(801))
                .andExpect(jsonPath("$.queueTicketId").value(901))
                .andExpect(jsonPath("$.sourcePaymentEventId").value("payment-event-1"))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        int published = dispatcher.dispatch(List.of(event));
        outboxEventRepository.saveAndFlush(event);

        assertThat(published).isEqualTo(1);
        assertThat(outboxEventRepository.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesQueueChangedEventToNotificationService() {
        NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
        RegistrationOutboxDispatcher dispatcher = new RegistrationOutboxDispatcher(outboxEventRepository,
                objectMapper, new OutpatientServiceClient(
                RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider()), notificationPublishClient);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("QueueChangedEvent", """
                {"eventId":"queue-event-1","eventType":"QueueChangedEvent","payload":{"queueTicketId":901,"registrationId":11,"patientId":501,"departmentId":12,"queueNo":"A001","status":"WAITING","reason":"payment-succeeded"}}
                """));

        int published = dispatcher.dispatch(List.of(event));

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        ArgumentCaptor<NotificationRequestedEventRequest> captor =
                ArgumentCaptor.forClass(NotificationRequestedEventRequest.class);
        verify(notificationPublishClient).publish(captor.capture(), org.mockito.ArgumentMatchers.eq("queue-event-1"),
                org.mockito.ArgumentMatchers.eq("notification:queue:queue-event-1"));
        assertThat(captor.getValue().notificationType()).isEqualTo("QUEUE_CHANGED");
        assertThat(captor.getValue().recipientRole()).isEqualTo("DOCTOR");
    }

    private OutboxEvent event(String eventType, String payloadJson) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId(eventType + "-" + System.nanoTime());
        event.setEventType(eventType);
        event.setEventVersion(1);
        event.setTopic("cloudclinic.registration");
        event.setRoutingKey("registration.paid.v1");
        event.setAggregateType("Registration");
        event.setAggregateId("11");
        event.setAggregateVersion(0);
        event.setPayloadJson(payloadJson);
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        return event;
    }

    private ServiceTokenProvider provider() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("cloudclinic-service-token-secret-must-be-at-least-32-bytes");
        return new ServiceTokenProvider(properties);
    }

    private RestClient.Builder restClientBuilder(String baseUrl) {
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        return RestClient.builder()
                .baseUrl(baseUrl)
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(mapper));
                });
    }
}

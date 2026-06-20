package com.neusoft.cloudclinic.billing.application;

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
import com.neusoft.cloudclinic.billing.BillingServiceApplication;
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
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@SpringBootTest(classes = BillingServiceApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:billing-outbox-dispatcher-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class BillingOutboxDispatcherTest {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        outboxEventRepository.deleteAll();
    }

    @Test
    void dispatchesRegistrationPaymentSucceededEventFromRealOutboxRow() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://registration-service:8106");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
        BillingOutboxDispatcher dispatcher = dispatcher(new RegistrationServiceClient(builder.build(), provider()),
                null, null, null, null, notificationPublishClient);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("PaymentSucceededEvent", """
                {"eventId":"payment-event-1","eventType":"PaymentSucceededEvent","traceId":"trace-17","payload":{"businessType":"REGISTRATION","businessId":11,"chargeBillId":701,"paymentRecordId":801}}
                """));

        server.expect(once(), requestTo(
                        "http://registration-service:8106/api/internal/registration/payments/succeeded"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-17"))
                .andExpect(header("Idempotency-Key", "payment-event-1"))
                .andExpect(jsonPath("$.eventId").value("payment-event-1"))
                .andExpect(jsonPath("$.registrationId").value(11))
                .andExpect(jsonPath("$.chargeBillId").value(701))
                .andExpect(jsonPath("$.paymentRecordId").value(801))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        int published = dispatcher.dispatch(List.of(event));
        outboxEventRepository.saveAndFlush(event);

        assertThat(published).isEqualTo(1);
        assertThat(outboxEventRepository.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.PUBLISHED);
        ArgumentCaptor<NotificationRequestedEventRequest> captor =
                ArgumentCaptor.forClass(NotificationRequestedEventRequest.class);
        verify(notificationPublishClient).publish(captor.capture(), org.mockito.ArgumentMatchers.eq("trace-17"),
                org.mockito.ArgumentMatchers.eq("notification:payment:payment-event-1"));
        assertThat(captor.getValue().notificationType()).isEqualTo("PAYMENT_STATUS_CHANGED");
        assertThat(captor.getValue().recipientRole()).isEqualTo("PATIENT");
        server.verify();
    }

    @Test
    void dispatchesMedicalTechPaymentSucceededEventWithOrderSnapshot() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://medical-tech-service:8106");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, new MedicalTechServiceClient(builder.build(), provider()),
                null, null, null);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("PaymentSucceededEvent", """
                {"eventId":"payment-event-mt","eventType":"PaymentSucceededEvent","traceId":"trace-mt","payload":{"businessType":"EXAMINATION","businessId":901,"medicalOrderId":901,"visitCaseId":801,"registrationId":701,"patientId":1001,"chargeBillId":711,"paymentRecordId":811,"itemId":601,"itemName":"胸部CT","doctorStaffId":301,"doctorProfileId":201,"departmentId":21,"departmentName":"放射科","amount":68.00,"paidAt":"2026-06-18T10:15:30"}}
                """));

        server.expect(once(), requestTo(
                        "http://medical-tech-service:8106/api/internal/medical-tech/payment-succeeded-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-mt"))
                .andExpect(header("Idempotency-Key", "payment-event-mt"))
                .andExpect(jsonPath("$.eventId").value("payment-event-mt"))
                .andExpect(jsonPath("$.businessType").value("EXAMINATION"))
                .andExpect(jsonPath("$.medicalOrderId").value(901))
                .andExpect(jsonPath("$.visitCaseId").value(801))
                .andExpect(jsonPath("$.itemName").value("胸部CT"))
                .andExpect(jsonPath("$.departmentName").value("放射科"))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        int published = dispatcher.dispatch(List.of(event));

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesTreatmentPaymentSucceededEvent() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://treatment-service:8107");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, null,
                new TreatmentServiceClient(builder.build(), provider()), null, null);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("PaymentSucceededEvent", """
                {"eventId":"payment-event-tr","eventType":"PaymentSucceededEvent","traceId":"trace-tr","payload":{"businessType":"TREATMENT","businessId":902,"medicalOrderId":902,"visitCaseId":802,"registrationId":702,"patientId":1002,"chargeBillId":712,"paymentRecordId":812,"itemId":602,"itemName":"雾化治疗","amount":28.00,"paidAt":"2026-06-18T10:16:30"}}
                """));

        server.expect(once(), requestTo(
                        "http://treatment-service:8107/api/internal/treatment/payment-succeeded-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-tr"))
                .andExpect(jsonPath("$.businessType").value("TREATMENT"))
                .andExpect(jsonPath("$.itemName").value("雾化治疗"))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        assertThat(dispatcher.dispatch(List.of(event))).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesPrescriptionPaymentSucceededEvent() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://prescription-service:8108");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, null, null,
                new PrescriptionServiceClient(builder.build(), provider()), null);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("PaymentSucceededEvent", """
                {"eventId":"payment-event-rx","eventType":"PaymentSucceededEvent","traceId":"trace-rx","payload":{"businessType":"PRESCRIPTION","businessId":903,"patientId":1003,"chargeBillId":713,"paymentRecordId":813,"amount":38.00,"paidAt":"2026-06-18T10:17:30"}}
                """));

        server.expect(once(), requestTo(
                        "http://prescription-service:8108/api/internal/prescription/payment-succeeded-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-rx"))
                .andExpect(jsonPath("$.businessType").value("PRESCRIPTION"))
                .andExpect(jsonPath("$.businessId").value(903))
                .andExpect(jsonPath("$.paidAmount").value(38.00))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        assertThat(dispatcher.dispatch(List.of(event))).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesMedicalTechRefundSucceededEvent() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://medical-tech-service:8106");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, new MedicalTechServiceClient(builder.build(), provider()),
                null, null, null);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("RefundSucceededEvent", """
                {"eventId":"refund-event-mt","eventType":"RefundSucceededEvent","traceId":"trace-rf-mt","producer":"billing-service","payload":{"refundId":901,"chargeBillId":711,"paymentRecordId":811,"businessType":"EXAMINATION","businessId":901,"patientId":1001,"amount":68.00,"status":"SUCCEEDED"}}
                """));

        server.expect(once(), requestTo(
                        "http://medical-tech-service:8106/api/internal/medical-tech/refund-terminal-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-rf-mt"))
                .andExpect(header("Idempotency-Key", "refund-event-mt"))
                .andExpect(jsonPath("$.eventId").value("refund-event-mt"))
                .andExpect(jsonPath("$.eventType").value("RefundSucceededEvent"))
                .andExpect(jsonPath("$.refundId").value(901))
                .andExpect(jsonPath("$.businessType").value("EXAMINATION"))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        assertThat(dispatcher.dispatch(List.of(event))).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesPharmacyRefundSucceededEvent() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://pharmacy-service:8110");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, null, null, null,
                new PharmacyServiceClient(builder.build(), provider()));
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("RefundSucceededEvent", """
                {"eventId":"refund-event-pharmacy","eventType":"RefundSucceededEvent","traceId":"trace-rf-pharmacy","producer":"billing-service","payload":{"refundId":931,"chargeBillId":731,"paymentRecordId":831,"businessType":"PHARMACY_RETURN","businessId":701,"patientId":1001,"amount":28.00,"status":"SUCCEEDED"}}
                """));

        server.expect(once(), requestTo(
                        "http://pharmacy-service:8110/api/internal/pharmacy/refund-terminal-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-rf-pharmacy"))
                .andExpect(header("Idempotency-Key", "refund-event-pharmacy"))
                .andExpect(jsonPath("$.eventId").value("refund-event-pharmacy"))
                .andExpect(jsonPath("$.refundId").value(931))
                .andExpect(jsonPath("$.businessType").value("PHARMACY_RETURN"))
                .andExpect(jsonPath("$.businessId").value(701))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        assertThat(dispatcher.dispatch(List.of(event))).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void dispatchesPharmacyRefundSucceededEventWithEventIdTraceFallback() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://pharmacy-service:8110");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BillingOutboxDispatcher dispatcher = dispatcher(null, null, null, null,
                new PharmacyServiceClient(builder.build(), provider()));
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("RefundSucceededEvent", """
                {"eventId":"refund-event-pharmacy-fallback","eventType":"RefundSucceededEvent","producer":"billing-service","payload":{"refundId":932,"chargeBillId":732,"paymentRecordId":832,"businessType":"PHARMACY_RETURN","businessId":702,"patientId":1002,"amount":18.00,"status":"SUCCEEDED"}}
                """));

        server.expect(once(), requestTo(
                        "http://pharmacy-service:8110/api/internal/pharmacy/refund-terminal-events"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "refund-event-pharmacy-fallback"))
                .andExpect(header("Idempotency-Key", "refund-event-pharmacy-fallback"))
                .andExpect(jsonPath("$.traceId").value("refund-event-pharmacy-fallback"))
                .andExpect(jsonPath("$.eventId").value("refund-event-pharmacy-fallback"))
                .andExpect(jsonPath("$.businessType").value("PHARMACY_RETURN"))
                .andRespond(withSuccess("{\"code\":\"SUCCESS\"}", MediaType.APPLICATION_JSON));

        assertThat(dispatcher.dispatch(List.of(event))).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        server.verify();
    }

    @Test
    void ignoresUnsupportedPaymentEvents() {
        BillingOutboxDispatcher dispatcher = dispatcher(
                new RegistrationServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider()),
                null, null, null, null);
        OutboxEvent event = outboxEventRepository.saveAndFlush(event("PaymentSucceededEvent", """
                {"eventId":"payment-event-2","eventType":"PaymentSucceededEvent","payload":{"businessType":"PHARMACY_RETURN","businessId":11,"chargeBillId":701,"paymentRecordId":801}}
                """));

        int published = dispatcher.dispatch(List.of(event));

        assertThat(published).isZero();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.NEW);
    }

    private BillingOutboxDispatcher dispatcher(RegistrationServiceClient registrationServiceClient,
            MedicalTechServiceClient medicalTechServiceClient, TreatmentServiceClient treatmentServiceClient,
            PrescriptionServiceClient prescriptionServiceClient, PharmacyServiceClient pharmacyServiceClient) {
        return dispatcher(registrationServiceClient, medicalTechServiceClient, treatmentServiceClient,
                prescriptionServiceClient, pharmacyServiceClient, mock(NotificationPublishClient.class));
    }

    private BillingOutboxDispatcher dispatcher(RegistrationServiceClient registrationServiceClient,
            MedicalTechServiceClient medicalTechServiceClient, TreatmentServiceClient treatmentServiceClient,
            PrescriptionServiceClient prescriptionServiceClient, PharmacyServiceClient pharmacyServiceClient,
            NotificationPublishClient notificationPublishClient) {
        ServiceTokenProvider provider = provider();
        return new BillingOutboxDispatcher(outboxEventRepository, objectMapper,
                registrationServiceClient == null
                        ? new RegistrationServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider)
                        : registrationServiceClient,
                medicalTechServiceClient == null
                        ? new MedicalTechServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider)
                        : medicalTechServiceClient,
                treatmentServiceClient == null
                        ? new TreatmentServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider)
                        : treatmentServiceClient,
                prescriptionServiceClient == null
                        ? new PrescriptionServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider)
                        : prescriptionServiceClient,
                pharmacyServiceClient == null
                        ? new PharmacyServiceClient(RestClient.builder().baseUrl("http://127.0.0.1:9").build(), provider)
                        : pharmacyServiceClient,
                notificationPublishClient);
    }

    private OutboxEvent event(String eventType, String payloadJson) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId(eventType + "-" + System.nanoTime());
        event.setEventType(eventType);
        event.setEventVersion(1);
        event.setTopic("cloudclinic.billing");
        event.setRoutingKey("billing.payment.succeeded.v1");
        event.setAggregateType("PaymentRecord");
        event.setAggregateId("801");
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
}

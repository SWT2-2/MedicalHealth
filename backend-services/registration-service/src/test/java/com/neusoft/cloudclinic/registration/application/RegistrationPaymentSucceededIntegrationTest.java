package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.registration.RegistrationServiceApplication;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.ApplyPaymentSucceededRequest;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = RegistrationServiceApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:registration-payment-integration-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none"
})
class RegistrationPaymentSucceededIntegrationTest {

    @Autowired
    private RegistrationApplicationService service;

    @Autowired
    private RegistrationRepository registrationRepository;

    @Autowired
    private QueueTicketRepository queueTicketRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        outboxEventRepository.deleteAll();
        queueTicketRepository.deleteAll();
        registrationRepository.deleteAll();
    }

    @Test
    void appliesPaymentSucceededAndWritesRealOutboxPayload() throws Exception {
        Registration registration = registration();
        registration = registrationRepository.saveAndFlush(registration);

        var response = service.applyPaymentSucceeded(new ApplyPaymentSucceededRequest(
                "payment-event-1", registration.getId(), 701L, 801L, "trace-17"));

        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.PAID);
        assertThat(response.status()).isEqualTo(RegistrationStatus.WAITING);
        QueueTicket queueTicket = queueTicketRepository.findByRegistrationId(registration.getId()).orElseThrow();
        assertThat(queueTicket.getQueueNo()).isEqualTo(1);

        List<OutboxEvent> events = outboxEventRepository.findAll();
        assertThat(events).extracting(OutboxEvent::getEventType)
                .contains("RegistrationPaidEvent", "QueueChangedEvent");
        OutboxEvent paidEvent = events.stream()
                .filter(event -> "RegistrationPaidEvent".equals(event.getEventType()))
                .findFirst().orElseThrow();
        assertThat(paidEvent.getStatus()).isIn(OutboxStatus.PUBLISHED, OutboxStatus.PARTIAL_FAILED);
        JsonNode envelope = objectMapper.readTree(paidEvent.getPayloadJson());
        JsonNode payload = envelope.path("payload");
        assertThat(envelope.path("traceId").asText()).isEmpty();
        assertThat(payload.path("sourcePaymentEventId").asText()).isEqualTo("payment-event-1");
        assertThat(payload.path("paymentRecordId").asLong()).isEqualTo(801L);
        assertThat(payload.path("chargeBillId").asLong()).isEqualTo(701L);
        assertThat(payload.path("queueTicketId").asLong()).isEqualTo(queueTicket.getId());
        assertThat(payload.path("departmentName").asText()).isEqualTo("全科门诊");
        assertThat(payload.path("doctorName").asText()).isEqualTo("医生A");
    }

    @Test
    void duplicatePaymentSucceededDoesNotRepublishRegistrationPaid() {
        Registration registration = registration();
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setStatus(RegistrationStatus.WAITING);
        registration.setChargeBillId(701L);
        registration.setQueueTicketId(901L);
        registrationRepository.saveAndFlush(registration);
        queueTicketRepository.saveAndFlush(queueTicket(registration.getId()));

        service.applyPaymentSucceeded(new ApplyPaymentSucceededRequest(
                "payment-event-1", registration.getId(), 701L, 801L, "trace-17"));

        assertThat(outboxEventRepository.findByStatus(OutboxStatus.NEW))
                .isEmpty();
    }

    private Registration registration() {
        Registration registration = new Registration();
        registration.setRegistrationNo("REGTEST");
        registration.setPatientId(501L);
        registration.setPreConsultationSessionId(1001L);
        registration.setScheduleId(2001L);
        registration.setDepartmentId(12L);
        registration.setDepartmentName("全科门诊");
        registration.setDoctorProfileId(21L);
        registration.setDoctorStaffId(301L);
        registration.setDoctorName("医生A");
        registration.setDoctorTitle("主任医师");
        registration.setAppointmentDate(LocalDate.of(2026, 6, 17));
        registration.setTimeSlot("上午");
        registration.setRegistrationFee(BigDecimal.valueOf(20));
        registration.setStatus(RegistrationStatus.WAITING_PAYMENT);
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        return registration;
    }

    private QueueTicket queueTicket(Long registrationId) {
        QueueTicket ticket = new QueueTicket();
        ticket.setRegistrationId(registrationId);
        ticket.setPatientId(501L);
        ticket.setDepartmentId(12L);
        ticket.setDoctorProfileId(21L);
        ticket.setAppointmentDate(LocalDate.of(2026, 6, 17));
        ticket.setQueueNo(4);
        ticket.setStatus(com.neusoft.cloudclinic.registration.domain.QueueTicketStatus.WAITING);
        return ticket;
    }
}

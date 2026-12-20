package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundCommand;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.registration.dto.CancelRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.RefundResponse;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DEF-004: once a paid registration refund is rejected and the registration returns to PAID, a
 * second cancellation must derive a brand new billing idempotency key instead of replaying the
 * rejected terminal record forever.
 */
class RegistrationRefundIdempotencyRegressionTest {

    private final RegistrationRepository registrationRepository = mock(RegistrationRepository.class);
    private final QueueTicketRepository queueTicketRepository = mock(QueueTicketRepository.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final RegistrationOutboxEventPublisher outboxEventPublisher =
            mock(RegistrationOutboxEventPublisher.class);
    private final RegistrationOutboxDispatcher outboxDispatcher = mock(RegistrationOutboxDispatcher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private RegistrationApplicationService service;

    @BeforeEach
    void setUp() {
        service = new RegistrationApplicationService(registrationRepository, queueTicketRepository,
                billingServiceClient, catalogServiceClient, patientServiceClient, outboxEventPublisher,
                outboxDispatcher, idempotencyService,
                new ObjectMapper().findAndRegisterModules());
        Answer<?> passthrough = invocation -> ((Supplier<?>) invocation.getArgument(5)).get();
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any()))
                .thenAnswer(passthrough);
    }

    @Test
    void refundRejectedThenCancelledAgainUsesNewVersionedIdempotencyKey() {
        Registration registration = paidRegistration(3L);
        QueueTicket ticket = waitingTicket();
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.findByRegistrationId(10L)).thenReturn(Optional.of(ticket));
        List<String> keys = new ArrayList<>();
        List<Long> refundIds = new ArrayList<>(List.of(200L, 201L));
        when(billingServiceClient.applyRefund(eq(99L), any(ApplyRefundCommand.class), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    keys.add(invocation.getArgument(2));
                    keys.add(invocation.getArgument(3));
                    Long refundId = refundIds.get(keys.size() / 2 - 1);
                    return new RefundResponse(refundId, "RF" + refundId, 99L, 300L, "REGISTRATION", 10L,
                            7L, new BigDecimal("20.00"), "APPLIED", "患者退号", null, null, null,
                            null, null, null, 0L);
                });

        service.cancel(patientUser(), 10L, new CancelRegistrationRequest("第一次退号"), "idem-cancel-1");

        assertThat(keys).containsExactly("registration-refund-10-v3", "registration-refund-10-v3");
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registration.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.REFUNDING);

        service.applyRefundTerminal(new ApplyRefundTerminalEventRequest("refund-rejected-event",
                "RefundRejectedEvent", 200L, 99L, 300L, "REGISTRATION", 10L, 7L,
                new BigDecimal("20.00"), "REJECTED", "billing-service", "source-event", "trace"));

        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.WAITING);
        assertThat(registration.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.PAID);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.WAITING);

        // The rejected refund update bumps the optimistic version in the database.
        ReflectionTestUtils.setField(registration, "version", 4L);

        service.cancel(patientUser(), 10L, new CancelRegistrationRequest("第二次退号"), "idem-cancel-2");

        assertThat(keys).containsExactly(
                "registration-refund-10-v3", "registration-refund-10-v3",
                "registration-refund-10-v4", "registration-refund-10-v4");
        assertThat(keys.get(3)).isNotEqualTo(keys.get(1));
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registration.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.REFUNDING);
    }

    private Registration paidRegistration(Long version) {
        Registration registration = new Registration();
        ReflectionTestUtils.setField(registration, "id", 10L);
        ReflectionTestUtils.setField(registration, "version", version);
        registration.setRegistrationNo("REGTEST10");
        registration.setPatientId(7L);
        registration.setScheduleId(2L);
        registration.setDepartmentId(1L);
        registration.setDepartmentName("全科门诊");
        registration.setDoctorProfileId(3L);
        registration.setDoctorStaffId(41L);
        registration.setDoctorName("王医生");
        registration.setAppointmentDate(LocalDate.now().plusDays(1));
        registration.setTimeSlot("MORNING");
        registration.setRegistrationFee(new BigDecimal("20.00"));
        registration.setStatus(RegistrationStatus.WAITING);
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setChargeBillId(99L);
        return registration;
    }

    private QueueTicket waitingTicket() {
        QueueTicket ticket = new QueueTicket();
        ReflectionTestUtils.setField(ticket, "id", 21L);
        ticket.setRegistrationId(10L);
        ticket.setPatientId(7L);
        ticket.setDepartmentId(1L);
        ticket.setDoctorProfileId(3L);
        ticket.setAppointmentDate(LocalDate.now());
        ticket.setQueueNo(1);
        ticket.setStatus(QueueTicketStatus.WAITING);
        return ticket;
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 7L, null, null, null,
                "default", 1L, 1L);
    }
}

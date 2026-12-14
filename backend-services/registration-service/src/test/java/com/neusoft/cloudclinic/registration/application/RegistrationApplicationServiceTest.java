package com.neusoft.cloudclinic.registration.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.ApplyPaymentSucceededRequest;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundCommand;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.registration.dto.CatalogScheduleSnapshot;
import com.neusoft.cloudclinic.registration.dto.CancelRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.CompleteRegistrationVisitRequest;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.RefundResponse;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.function.Supplier;
import org.mockito.ArgumentCaptor;

class RegistrationApplicationServiceTest {

    private final RegistrationRepository registrationRepository = mock(RegistrationRepository.class);
    private final QueueTicketRepository queueTicketRepository = mock(QueueTicketRepository.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final RegistrationOutboxEventPublisher outboxEventPublisher = mock(RegistrationOutboxEventPublisher.class);
    private final RegistrationOutboxDispatcher outboxDispatcher = mock(RegistrationOutboxDispatcher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final RegistrationApplicationService service = new RegistrationApplicationService(registrationRepository,
            queueTicketRepository, billingServiceClient, catalogServiceClient, patientServiceClient,
            outboxEventPublisher, outboxDispatcher, idempotencyService, new ObjectMapper().findAndRegisterModules());

    RegistrationApplicationServiceTest() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
    }

    @Test
    void createCreatesBillAndBindsPreConsultation() {
        when(catalogServiceClient.reserveSchedule(eq(2L), any(), notNull()))
                .thenReturn(new ReserveCatalogScheduleResult(true, null, catalogSchedule()));
        when(registrationRepository.save(any(Registration.class))).thenAnswer(invocation -> {
            Registration registration = invocation.getArgument(0);
            ReflectionTestUtils.setField(registration, "id", 10L);
            return registration;
        });
        when(billingServiceClient.createRegistrationBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(99L, "UNPAID", true));

        var response = service.create(patientUser(), createRequest(), "idem-create-1");

        assertThat(response.patientId()).isEqualTo(7L);
        assertThat(response.status()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);
        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.UNPAID);
        assertThat(response.chargeBillId()).isEqualTo(99L);
        ArgumentCaptor<Registration> registrationCaptor = ArgumentCaptor.forClass(Registration.class);
        verify(registrationRepository).save(registrationCaptor.capture());
        assertThat(registrationCaptor.getValue().getDepartmentId()).isEqualTo(11L);
        assertThat(registrationCaptor.getValue().getDepartmentName()).isEqualTo("真实内科");
        assertThat(registrationCaptor.getValue().getDoctorProfileId()).isEqualTo(31L);
        assertThat(registrationCaptor.getValue().getDoctorStaffId()).isEqualTo(41L);
        assertThat(registrationCaptor.getValue().getDoctorName()).isEqualTo("真实医生");
        assertThat(registrationCaptor.getValue().getAppointmentDate()).isEqualTo(LocalDate.now().plusDays(1));
        assertThat(registrationCaptor.getValue().getTimeSlot()).isEqualTo("MORNING");
        assertThat(registrationCaptor.getValue().getRegistrationFee()).isEqualByComparingTo("35.00");
        ArgumentCaptor<String> billingTraceCaptor = ArgumentCaptor.forClass(String.class);
        verify(billingServiceClient).createRegistrationBill(any(), billingTraceCaptor.capture());
        ArgumentCaptor<String> patientTraceCaptor = ArgumentCaptor.forClass(String.class);
        verify(patientServiceClient).bindPreConsultationToRegistration(eq(5L), eq(10L), eq(7L), patientTraceCaptor.capture());
        assertThat(billingTraceCaptor.getValue()).isNotBlank();
        assertThat(patientTraceCaptor.getValue()).isEqualTo(billingTraceCaptor.getValue());
        verify(outboxEventPublisher).publish(eq("RegistrationCreatedEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.created.v1"), any());
    }

    @Test
    void createRejectsUnavailableCatalogScheduleBeforeSavingRegistration() {
        when(catalogServiceClient.reserveSchedule(eq(2L), any(), notNull()))
                .thenReturn(new ReserveCatalogScheduleResult(false, "剩余号源不足", null));

        assertThatThrownBy(() -> service.create(patientUser(), createRequest(), "idem-create-1"))
                .isInstanceOf(BusinessException.class);

        verify(registrationRepository, never()).save(any());
        verify(billingServiceClient, never()).createRegistrationBill(any(), any());
        verify(patientServiceClient, never()).bindPreConsultationToRegistration(any(), any(), any(), any());
    }

    @Test
    void createRejectsDuplicateActiveRegistrationBeforeReservingSchedule() {
        when(registrationRepository.existsByPatientIdAndScheduleIdAndStatusNotIn(eq(7L), eq(2L), any()))
                .thenReturn(true);

        assertThatThrownBy(() -> service.create(patientUser(), createRequest(), "idem-duplicate-1"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请勿重复挂号");

        verify(catalogServiceClient, never()).reserveSchedule(any(), any(), any());
        verify(registrationRepository, never()).save(any());
        verify(billingServiceClient, never()).createRegistrationBill(any(), any());
        verify(patientServiceClient, never()).bindPreConsultationToRegistration(any(), any(), any(), any());
    }

    @Test
    void retryDueCompensationsCreatesPendingRegistrationBills() {
        Registration registration = paidTargetRegistration();
        registration.setStatus(RegistrationStatus.WAIT_PAY_BILL_PENDING);
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registration.setChargeBillId(null);
        registration.setCompensationStatus("PENDING");
        registration.setCompensationAction("CREATE_CHARGE_BILL");
        registration.setNextCompensationRetryAt(java.time.LocalDateTime.now().minusSeconds(1));
        when(registrationRepository.findByCompensationStatusAndNextCompensationRetryAtBefore(eq("PENDING"), any()))
                .thenReturn(List.of(registration));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(billingServiceClient.createRegistrationBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(199L, "UNPAID", true));

        int retried = service.retryDueCompensations();

        assertThat(retried).isEqualTo(1);
        assertThat(registration.getChargeBillId()).isEqualTo(199L);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);
        assertThat(registration.getCompensationStatus()).isNull();
    }

    @Test
    void cashierCanCreateOfflineRegistrationForRequestedPatient() {
        when(catalogServiceClient.reserveSchedule(eq(2L), any(), notNull()))
                .thenReturn(new ReserveCatalogScheduleResult(true, null, catalogSchedule()));
        when(registrationRepository.save(any(Registration.class))).thenAnswer(invocation -> {
            Registration registration = invocation.getArgument(0);
            ReflectionTestUtils.setField(registration, "id", 10L);
            return registration;
        });
        when(billingServiceClient.createRegistrationBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(99L, "UNPAID", true));

        var request = new CreateRegistrationRequest(700001L, null, 2L, null, null, null, null,
                null, "主任医师", null, null, null);

        var response = service.create(cashierUser(), request, "idem-cashier-create-1");

        assertThat(response.patientId()).isEqualTo(700001L);
        ArgumentCaptor<Registration> registrationCaptor = ArgumentCaptor.forClass(Registration.class);
        verify(registrationRepository).save(registrationCaptor.capture());
        assertThat(registrationCaptor.getValue().getPatientId()).isEqualTo(700001L);
        assertThat(registrationCaptor.getValue().getChargeBillId()).isEqualTo(99L);
    }

    @Test
    void cashierCanCancelOfflineRegistrationForAnyPatient() {
        Registration registration = paidTargetRegistration();
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registration.setChargeBillId(null);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        var response = service.cancel(cashierUser(), 10L, null, "idem-cashier-cancel-1");

        assertThat(response.status()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.CANCELLED);
    }

    @Test
    void paidRegistrationCancelCreatesRefundInsteadOfOnlyMarkingRefunding() {
        Registration registration = paidTargetRegistration();
        registration.setStatus(RegistrationStatus.WAITING);
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setChargeBillId(99L);
        QueueTicket ticket = queueTicket(QueueTicketStatus.WAITING);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.findByRegistrationId(10L)).thenReturn(Optional.of(ticket));
        when(billingServiceClient.applyRefund(eq(99L), any(ApplyRefundCommand.class), any(), any()))
                .thenReturn(new RefundResponse(200L, "RF200", 99L, 300L, "REGISTRATION", 10L, 7L,
                        BigDecimal.valueOf(20), "APPLIED", "患者退号", null, null, null,
                        null, null, null, 0L));

        var response = service.cancel(patientUser(), 10L, new CancelRegistrationRequest("患者退号"), "idem-refund-1");

        assertThat(response.status()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.REFUNDING);
        ArgumentCaptor<ApplyRefundCommand> refundCaptor = ArgumentCaptor.forClass(ApplyRefundCommand.class);
        verify(billingServiceClient).applyRefund(eq(99L), refundCaptor.capture(), any(), any());
        assertThat(refundCaptor.getValue().businessType()).isEqualTo("REGISTRATION");
        assertThat(refundCaptor.getValue().businessId()).isEqualTo(10L);
        assertThat(refundCaptor.getValue().amount()).isEqualByComparingTo("20");
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.CANCELLED);
    }

    @Test
    void failedPaidRegistrationRefundRestoresPaidWaitingState() {
        Registration registration = paidTargetRegistration();
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setPaymentStatus(RegistrationPaymentStatus.REFUNDING);
        registration.setChargeBillId(99L);
        QueueTicket ticket = new QueueTicket();
        ReflectionTestUtils.setField(ticket, "id", 88L);
        ticket.setRegistrationId(10L);
        ticket.setPatientId(7L);
        ticket.setDepartmentId(1L);
        ticket.setDoctorProfileId(3L);
        ticket.setAppointmentDate(LocalDate.now());
        ticket.setQueueNo(1);
        ticket.setStatus(QueueTicketStatus.CANCELLED);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.findByRegistrationId(10L)).thenReturn(Optional.of(ticket));

        var response = service.applyRefundTerminal(new ApplyRefundTerminalEventRequest("refund-failed-event",
                "RefundFailedEvent", 200L, 99L, 300L, "REGISTRATION", 10L, 7L,
                BigDecimal.valueOf(20), "FAILED", "billing-service", "source-event", "trace"));

        assertThat(response.status()).isEqualTo(RegistrationStatus.WAITING);
        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.PAID);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.WAITING);
    }

    @Test
    void applyPaymentSucceededCreatesWaitingQueueTicket() {
        Registration registration = paidTargetRegistration();
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.countByDoctorProfileIdAndAppointmentDate(3L, LocalDate.now())).thenReturn(2L);
        when(queueTicketRepository.save(any(QueueTicket.class))).thenAnswer(invocation -> {
            QueueTicket ticket = invocation.getArgument(0);
            ReflectionTestUtils.setField(ticket, "id", 21L);
            return ticket;
        });

        var response = service.applyPaymentSucceeded(
                new ApplyPaymentSucceededRequest("pay-event-1", 10L, 99L, 100L, "trace"));

        assertThat(response.status()).isEqualTo(RegistrationStatus.WAITING);
        assertThat(response.paymentStatus()).isEqualTo(RegistrationPaymentStatus.PAID);
        assertThat(response.queueTicketId()).isEqualTo(21L);
        ArgumentCaptor<Map> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outboxEventPublisher).publish(eq("RegistrationPaidEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.paid.v1"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue())
                .containsEntry("registrationId", 10L)
                .containsEntry("registrationNo", "REGTEST")
                .containsEntry("patientId", 7L)
                .containsEntry("departmentId", 1L)
                .containsEntry("departmentName", "全科门诊")
                .containsEntry("doctorProfileId", 3L)
                .containsEntry("doctorName", "王医生")
                .containsEntry("appointmentDate", LocalDate.now().toString())
                .containsEntry("chargeBillId", 99L)
                .containsEntry("queueTicketId", 21L)
                .containsEntry("paymentRecordId", 100L)
                .containsEntry("sourcePaymentEventId", "pay-event-1")
                .containsEntry("traceId", "trace")
                .containsEntry("status", "WAITING")
                .containsEntry("paymentStatus", "PAID");
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void duplicatePaymentSucceededDoesNotRepublishRegistrationPaid() {
        Registration registration = paidTargetRegistration();
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setStatus(RegistrationStatus.WAITING);
        registration.setChargeBillId(99L);
        registration.setQueueTicketId(21L);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        var response = service.applyPaymentSucceeded(
                new ApplyPaymentSucceededRequest("pay-event-1", 10L, 99L, 100L, "trace"));

        assertThat(response.queueTicketId()).isEqualTo(21L);
        verify(queueTicketRepository, never()).save(any());
        verify(outboxEventPublisher, never()).publish(eq("RegistrationPaidEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.paid.v1"), any());
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void callNextMovesWaitingTicketToCalled() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.WAITING);
        when(queueTicketRepository.findByDoctorProfileIdAndAppointmentDateAndStatusOrderByQueueNoAsc(
                3L, LocalDate.now(), QueueTicketStatus.WAITING)).thenReturn(List.of(ticket));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(paidTargetRegistration()));

        var response = service.callNext(doctorUser(), 3L, LocalDate.now(), "idem-call-next-1");

        assertThat(response.status()).isEqualTo(QueueTicketStatus.CALLED);
        assertThat(ticket.getCalledAt()).isNotNull();
        verify(outboxEventPublisher).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void callNextRejectsCancelledRefundingRegistrationEvenIfTicketIsWaiting() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.WAITING);
        Registration registration = paidTargetRegistration();
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setPaymentStatus(RegistrationPaymentStatus.REFUNDING);
        when(queueTicketRepository.findByDoctorProfileIdAndAppointmentDateAndStatusOrderByQueueNoAsc(
                3L, LocalDate.now(), QueueTicketStatus.WAITING)).thenReturn(List.of(ticket));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        assertThatThrownBy(() -> service.callNext(doctorUser(), 3L, LocalDate.now(), "idem-call-next-refunding"))
                .isInstanceOf(BusinessException.class);

        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.WAITING);
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void skipRejectsTicketThatWasNotCalled() {
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(queueTicket(QueueTicketStatus.WAITING)));

        assertThatThrownBy(() -> service.skip(doctorUser(), 21L, "idem-skip-1")).isInstanceOf(BusinessException.class);
    }

    @Test
    void patientCannotAdvanceQueueTicket() {
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(queueTicket(QueueTicketStatus.CALLED)));

        assertThatThrownBy(() -> service.accept(patientUser(), 21L, "idem-accept-1")).isInstanceOf(BusinessException.class);

        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void queueAcceptDispatchesOutboxImmediately() {
        Registration registration = paidTargetRegistration();
        registration.setStatus(RegistrationStatus.CALLED);
        QueueTicket ticket = queueTicket(QueueTicketStatus.CALLED);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        var response = service.accept(doctorUser(), 21L, "idem-accept-dispatch");

        assertThat(response.status()).isEqualTo(QueueTicketStatus.IN_CONSULTATION);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.IN_CONSULTATION);
        verify(outboxEventPublisher).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void completeRegistrationVisitClosesRegistrationAndQueueTicket() {
        Registration registration = paidTargetRegistration();
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setStatus(RegistrationStatus.IN_CONSULTATION);
        registration.setQueueTicketId(21L);
        QueueTicket ticket = queueTicket(QueueTicketStatus.IN_CONSULTATION);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.findByRegistrationId(10L)).thenReturn(Optional.of(ticket));

        var response = service.completeRegistrationVisit(new CompleteRegistrationVisitRequest(
                "case-archived:800", 10L, 1L, 700L, 800L, "CA1",
                java.time.LocalDateTime.of(2026, 6, 29, 10, 30), "trace-800"));

        assertThat(response.status()).isEqualTo(RegistrationStatus.COMPLETED);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.COMPLETED);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.DONE);
        assertThat(ticket.getFinishedAt()).isNotNull();
        verify(outboxEventPublisher).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxEventPublisher).publish(eq("RegistrationCompletedEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.completed.v1"), any());
    }

    @Test
    void queueCompleteDoesNotCompleteRegistrationBeforeArchiveEvent() {
        Registration registration = paidTargetRegistration();
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setStatus(RegistrationStatus.IN_CONSULTATION);
        QueueTicket ticket = queueTicket(QueueTicketStatus.IN_CONSULTATION);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        var response = service.complete(doctorUser(), 21L, "idem-queue-complete-1");

        assertThat(response.status()).isEqualTo(QueueTicketStatus.DONE);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.IN_CONSULTATION);
        verify(outboxEventPublisher, never()).publish(eq("RegistrationCompletedEvent"), eq("Registration"), any(),
                any(), eq("registration.completed.v1"), any());
    }

    @Test
    void nurseCanSkipTicketInSameDepartment() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.CALLED);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(paidTargetRegistration()));

        var response = service.skip(nurseUser(), 21L, "idem-skip-2");

        assertThat(response.status()).isEqualTo(QueueTicketStatus.SKIPPED);
        verify(outboxEventPublisher).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void doctorCannotCallOtherDoctorTicket() {
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(queueTicket(QueueTicketStatus.WAITING)));

        assertThatThrownBy(() -> service.call(otherDoctorUser(), 21L, "idem-call-1")).isInstanceOf(BusinessException.class);

        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 7L, null,
                null, null, "default", 1, 1);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null, 301L,
                1L, 3L, "default", 1, 1);
    }

    private CurrentUserInfo otherDoctorUser() {
        return new CurrentUserInfo(3L, "DOCTOR", Set.of("DOCTOR"), null, 302L,
                1L, 4L, "default", 1, 1);
    }

    private CurrentUserInfo nurseUser() {
        return new CurrentUserInfo(4L, "NURSE", Set.of("NURSE"), null, 401L,
                1L, null, "default", 1, 1);
    }

    private CurrentUserInfo cashierUser() {
        return new CurrentUserInfo(5L, "CASHIER", Set.of("CASHIER"), null, 501L,
                null, null, "default", 1, 1);
    }

    private CreateRegistrationRequest createRequest() {
        return new CreateRegistrationRequest(null, 5L, 2L, 1L, "全科门诊", 3L, 4L,
                "王医生", "主任医师", LocalDate.now(), "上午", BigDecimal.valueOf(20));
    }

    private CatalogScheduleSnapshot catalogSchedule() {
        return new CatalogScheduleSnapshot(2L, 31L, 41L, "真实医生", 11L, "真实内科",
                LocalDate.now().plusDays(1), "MORNING", 30, 8, new BigDecimal("35.00"), "OPEN", 6L);
    }

    private Registration paidTargetRegistration() {
        Registration registration = new Registration();
        ReflectionTestUtils.setField(registration, "id", 10L);
        registration.setRegistrationNo("REGTEST");
        registration.setPatientId(7L);
        registration.setDepartmentId(1L);
        registration.setDepartmentName("全科门诊");
        registration.setDoctorProfileId(3L);
        registration.setDoctorName("王医生");
        registration.setAppointmentDate(LocalDate.now());
        registration.setTimeSlot("上午");
        registration.setRegistrationFee(BigDecimal.valueOf(20));
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registration.setStatus(RegistrationStatus.WAITING_PAYMENT);
        return registration;
    }

    private QueueTicket queueTicket(QueueTicketStatus status) {
        QueueTicket ticket = new QueueTicket();
        ReflectionTestUtils.setField(ticket, "id", 21L);
        ticket.setRegistrationId(10L);
        ticket.setPatientId(7L);
        ticket.setDepartmentId(1L);
        ticket.setDoctorProfileId(3L);
        ticket.setAppointmentDate(LocalDate.now());
        ticket.setQueueNo(1);
        ticket.setStatus(status);
        return ticket;
    }
}

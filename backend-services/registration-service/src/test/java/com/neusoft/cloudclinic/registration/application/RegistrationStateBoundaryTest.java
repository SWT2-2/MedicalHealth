package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.ApplyPaymentSucceededRequest;
import com.neusoft.cloudclinic.registration.dto.CancelRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.CompleteRegistrationVisitRequest;
import com.neusoft.cloudclinic.registration.dto.CreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Task 25: state-machine and resource boundary guards of {@link RegistrationApplicationService}.
 *
 * <p>Every case asserts the concrete {@link ErrorCode} plus the untouched persisted state and the
 * downstream side effects that must never happen (refund, bill creation, quota release, queue
 * event publishing), so a guard that silently degrades into "best effort" is caught here.</p>
 */
class RegistrationStateBoundaryTest {

    private final RegistrationRepository registrationRepository = mock(RegistrationRepository.class);
    private final QueueTicketRepository queueTicketRepository = mock(QueueTicketRepository.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final RegistrationOutboxEventPublisher outboxEventPublisher = mock(RegistrationOutboxEventPublisher.class);
    private final RegistrationOutboxDispatcher outboxDispatcher = mock(RegistrationOutboxDispatcher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private final RegistrationApplicationService service = new RegistrationApplicationService(
            registrationRepository, queueTicketRepository, billingServiceClient, catalogServiceClient,
            patientServiceClient, outboxEventPublisher, outboxDispatcher, idempotencyService,
            new ObjectMapper().findAndRegisterModules());

    RegistrationStateBoundaryTest() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
    }

    @ParameterizedTest(name = "cancel rejects registration in status {0}")
    @EnumSource(value = RegistrationStatus.class, names = {"CANCELLED", "COMPLETED", "CALLED", "IN_CONSULTATION"})
    void cancelRejectsRegistrationWhoseVisitAlreadyStartedOrEnded(RegistrationStatus status) {
        Registration registration = waitingRegistration();
        registration.setStatus(status);
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setChargeBillId(99L);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.cancel(patientUser(), 10L, new CancelRegistrationRequest("重复退号"), "idem-cancel-boundary"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(registration.getStatus()).isEqualTo(status);
        assertThat(registration.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.PAID);
        assertThat(registration.getCancelReason()).isNull();
        assertThat(registration.getCancelledAt()).isNull();
        verify(billingServiceClient, never()).applyRefund(any(), any(), any(), any());
        verify(billingServiceClient, never()).cancelUnpaidChargeBill(any(), any(), any());
        verify(queueTicketRepository, never()).findByRegistrationId(anyLong());
        verify(outboxEventPublisher, never()).publish(eq("RegistrationCancelledEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.cancelled.v1"), any());
    }

    @Test
    void cancelRejectsRegistrationWhoseQueueTicketWasAlreadyCalled() {
        Registration registration = waitingRegistration();
        QueueTicket ticket = queueTicket(QueueTicketStatus.CALLED);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));
        when(queueTicketRepository.findByRegistrationId(10L)).thenReturn(Optional.of(ticket));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.cancel(patientUser(), 10L, new CancelRegistrationRequest("退号"), "idem-cancel-called"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage())
                .isEqualTo("就诊已开始或已完成，无法直接退号，请走收费处人工退费流程");
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.WAITING);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.CALLED);
        verify(billingServiceClient, never()).applyRefund(any(), any(), any(), any());
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void createRejectsRegistrationWhenScheduleReservationIsRejected() {
        when(catalogServiceClient.reserveSchedule(eq(2L), any(), notNull()))
                .thenReturn(new ReserveCatalogScheduleResult(false, "剩余号源不足", null));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.create(patientUser(), createRequest(), "idem-create-no-slot"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("剩余号源不足");
        verify(registrationRepository, never()).save(any());
        verify(billingServiceClient, never()).createRegistrationBill(any(), any());
        verify(patientServiceClient, never()).bindPreConsultationToRegistration(any(), any(), any(), any());
        // Nothing was decremented remotely, so the quota must not be "released" either.
        verify(catalogServiceClient, never()).releaseSchedule(any(), any(), any(), any());
    }

    @Test
    void createRejectsReservationThatCarriesNoScheduleSnapshot() {
        when(catalogServiceClient.reserveSchedule(eq(2L), any(), notNull()))
                .thenReturn(new ReserveCatalogScheduleResult(true, null, null));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.create(patientUser(), createRequest(), "idem-create-empty-schedule"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isNull();
        verify(registrationRepository, never()).save(any());
        verify(billingServiceClient, never()).createRegistrationBill(any(), any());
        verify(patientServiceClient, never()).bindPreConsultationToRegistration(any(), any(), any(), any());
        verify(catalogServiceClient, never()).releaseSchedule(any(), any(), any(), any());
    }

    @Test
    void paymentSucceededIsRejectedForCancelledRegistration() {
        Registration registration = waitingRegistration();
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
        registration.setChargeBillId(99L);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.applyPaymentSucceeded(
                        new ApplyPaymentSucceededRequest("pay-event-late", 10L, 99L, 100L, "trace")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo(ErrorCode.STATE_CONFLICT.message());
        assertThat(registration.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.CANCELLED);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registration.getQueueTicketId()).isNull();
        verify(queueTicketRepository, never()).save(any());
        verify(outboxEventPublisher, never()).publish(eq("RegistrationPaidEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.paid.v1"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void completeVisitIsRejectedForCancelledRegistration() {
        Registration registration = waitingRegistration();
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
        registration.setChargeBillId(99L);
        when(registrationRepository.findById(10L)).thenReturn(Optional.of(registration));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.completeRegistrationVisit(new CompleteRegistrationVisitRequest(
                        "case-archived:800", 10L, 1L, 700L, 800L, "CA1",
                        LocalDateTime.of(2026, 6, 29, 10, 30), "trace-800")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("已取消挂号不能完成就诊");
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        verify(queueTicketRepository, never()).findByRegistrationId(anyLong());
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), any(),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxEventPublisher, never()).publish(eq("RegistrationCompletedEvent"), eq("Registration"), eq(10L),
                any(), eq("registration.completed.v1"), any());
    }

    @Test
    void callRejectsTicketThatIsAlreadyInConsultation() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.IN_CONSULTATION);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.call(doctorUser(), 21L, "idem-call-boundary"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.IN_CONSULTATION);
        assertThat(ticket.getCalledAt()).isNull();
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
    }

    @Test
    void acceptRejectsTicketThatWasNeverCalled() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.WAITING);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.accept(doctorUser(), 21L, "idem-accept-boundary"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.WAITING);
        assertThat(ticket.getAcceptedAt()).isNull();
        verify(registrationRepository, never()).findById(anyLong());
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void recallRejectsTicketThatWasNotSkipped() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.CALLED);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.recall(doctorUser(), 21L, "idem-recall-boundary"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.CALLED);
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void completeQueueTicketRejectsTicketThatIsStillCalled() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.CALLED);
        when(queueTicketRepository.findById(21L)).thenReturn(Optional.of(ticket));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.complete(doctorUser(), 21L, "idem-complete-boundary"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ticket.getStatus()).isEqualTo(QueueTicketStatus.CALLED);
        assertThat(ticket.getFinishedAt()).isNull();
        verify(outboxEventPublisher, never()).publish(eq("QueueChangedEvent"), eq("QueueTicket"), eq(21L),
                any(), eq("registration.queue.changed.v1"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 7L, null,
                null, null, "default", 1, 1);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null, 301L,
                1L, 3L, "default", 1, 1);
    }

    private CreateRegistrationRequest createRequest() {
        return new CreateRegistrationRequest(null, 5L, 2L, 1L, "全科门诊", 3L, 4L,
                "王医生", "主任医师", LocalDate.now(), "上午", BigDecimal.valueOf(20));
    }

    private Registration waitingRegistration() {
        Registration registration = new Registration();
        ReflectionTestUtils.setField(registration, "id", 10L);
        registration.setRegistrationNo("REGTEST");
        registration.setPatientId(7L);
        registration.setScheduleId(2L);
        registration.setDepartmentId(1L);
        registration.setDepartmentName("全科门诊");
        registration.setDoctorProfileId(3L);
        registration.setDoctorName("王医生");
        registration.setAppointmentDate(LocalDate.now());
        registration.setTimeSlot("上午");
        registration.setRegistrationFee(BigDecimal.valueOf(20));
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registration.setStatus(RegistrationStatus.WAITING);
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
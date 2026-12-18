package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.AiCreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.AiRegistrationResult;
import com.neusoft.cloudclinic.registration.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CatalogScheduleSnapshot;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Contract tests for the T4-1 Tool Calling registration entry point.
 *
 * <p>The pre-consultation pre-check must reject before any quota reservation or bill creation, and
 * a failed strict binding must be compensated with a bill cancellation plus a quota release.</p>
 */
class RegistrationApplicationServiceAiCreateTest {

    private final RegistrationRepository registrationRepository = mock(RegistrationRepository.class);
    private final QueueTicketRepository queueTicketRepository = mock(QueueTicketRepository.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final RegistrationOutboxEventPublisher outboxEventPublisher = mock(RegistrationOutboxEventPublisher.class);
    private final RegistrationOutboxDispatcher outboxDispatcher = mock(RegistrationOutboxDispatcher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private final RegistrationApplicationService service = new RegistrationApplicationService(
            registrationRepository,
            queueTicketRepository,
            billingServiceClient,
            catalogServiceClient,
            patientServiceClient,
            outboxEventPublisher,
            outboxDispatcher,
            idempotencyService,
            new ObjectMapper().findAndRegisterModules());

    @BeforeEach
    void setUp() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
        when(registrationRepository.save(any(Registration.class))).thenAnswer(invocation -> {
            Registration registration = invocation.getArgument(0);
            ReflectionTestUtils.setField(registration, "id", 900L);
            return registration;
        });
    }

    @Test
    void rejectsCrossPatientPreConsultationBeforeReservingQuotaOrCreatingBill() {
        when(patientServiceClient.validatePreConsultationBindable(501L, 100L, "trace-ai-1"))
                .thenReturn(new PatientServiceClient.PreConsultationBindableCheck(501L, 100L, false,
                        "PATIENT_MISMATCH", 700L));

        assertThatThrownBy(() -> service.createForAi(patientActor(100L, 100L),
                new AiCreateRegistrationRequest(null, 3001L, 501L), "ai-reg-key-1", "trace-ai-1"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PATIENT_MISMATCH")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));

        verifyNoInteractions(catalogServiceClient);
        verifyNoInteractions(billingServiceClient);
        verify(registrationRepository, never()).save(any(Registration.class));
    }

    @Test
    void rejectsAlreadyBoundPreConsultationBeforeReservingQuotaOrCreatingBill() {
        when(patientServiceClient.validatePreConsultationBindable(502L, 100L, "trace-ai-2"))
                .thenReturn(new PatientServiceClient.PreConsultationBindableCheck(502L, 100L, false,
                        "ALREADY_BOUND", 704L));

        assertThatThrownBy(() -> service.createForAi(patientActor(100L, 100L),
                new AiCreateRegistrationRequest(null, 3001L, 502L), "ai-reg-key-2", "trace-ai-2"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ALREADY_BOUND");

        verify(catalogServiceClient, never()).reserveSchedule(any(), any(), anyString());
        verify(billingServiceClient, never()).createRegistrationBill(any(), any());
    }

    @Test
    void rejectsPatientActingForAnotherPatientBeforeContactingDownstreams() {
        assertThatThrownBy(() -> service.createForAi(patientActor(100L, 200L),
                new AiCreateRegistrationRequest(null, 3001L, 501L), "ai-reg-key-3", "trace-ai-3"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN))
                .hasMessageContaining("患者只能为本人创建挂号");

        verifyNoInteractions(patientServiceClient, catalogServiceClient, billingServiceClient);
    }

    @Test
    void rejectsAdminWithoutTargetPatient() {
        assertThatThrownBy(() -> service.createForAi(
                new InternalActorEnvelope(1L, "ADMIN", 20L, null, null, null, "default"),
                new AiCreateRegistrationRequest(null, 3001L, null), "ai-reg-key-4", "trace-ai-4"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(patientServiceClient, catalogServiceClient, billingServiceClient);
    }

    @Test
    void rejectsDoctorRoleBecauseOnlyPatientsAndAdminsCreateRegistrations() {
        assertThatThrownBy(() -> service.createForAi(
                new InternalActorEnvelope(1L, "DOCTOR", 20L, null, 100L, 20L, "default"),
                new AiCreateRegistrationRequest(null, 3001L, null), "ai-reg-key-5", "trace-ai-5"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前角色不允许通过 AI 创建挂号");

        verifyNoInteractions(patientServiceClient, catalogServiceClient, billingServiceClient);
    }

    @Test
    void createsRegistrationAndBindsPreConsultationSession() {
        stubHappyPath();

        AiRegistrationResult result = service.createForAi(patientActor(100L, 100L),
                new AiCreateRegistrationRequest(null, 3001L, 501L), "ai-reg-key-6", "trace-ai-6");

        assertThat(result.registrationId()).isEqualTo(900L);
        assertThat(result.registrationNo()).startsWith("REG");
        assertThat(result.status()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);
        assertThat(result.registrationFee()).isEqualByComparingTo(new BigDecimal("15.00"));
        assertThat(result.chargeBillId()).isEqualTo(7001L);
        verify(patientServiceClient).validatePreConsultationBindable(501L, 100L, "trace-ai-6");
        verify(patientServiceClient).bindPreConsultationToRegistrationStrict(501L, 900L, 100L, "trace-ai-6");
        verify(billingServiceClient, never()).cancelUnpaidChargeBill(any(), any(), any());
    }

    @Test
    void compensatesCancellingBillAndReleasingQuotaWhenStrictBindingFails() {
        stubHappyPath();
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                        "patient-service pre-consultation binding failed"))
                .when(patientServiceClient)
                .bindPreConsultationToRegistrationStrict(501L, 900L, 100L, "trace-ai-7");
        when(billingServiceClient.cancelUnpaidChargeBill(eq(7001L), any(), any()))
                .thenReturn(new CancelChargeBillResult(7001L, "CANCELLED", true));

        AiRegistrationResult result = service.createForAi(patientActor(100L, 100L),
                new AiCreateRegistrationRequest(null, 3001L, 501L), "ai-reg-key-7", "trace-ai-7");

        assertThat(result.status()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(result.registrationId()).isEqualTo(900L);
        verify(billingServiceClient).cancelUnpaidChargeBill(eq(7001L), any(), any());
        verify(catalogServiceClient).releaseSchedule(eq(3001L), eq(100L), anyLong(), anyString());
        Registration persisted = persistedRegistration();
        assertThat(persisted.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(persisted.getCancelReason()).contains("预问诊会话绑定失败");
    }

    @Test
    void keepsCompensationTaskWhenBillCancellationFailsDuringBindingRollback() {
        stubHappyPath();
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "bind failed"))
                .when(patientServiceClient)
                .bindPreConsultationToRegistrationStrict(501L, 900L, 100L, "trace-ai-8");
        when(billingServiceClient.cancelUnpaidChargeBill(eq(7001L), any(), any()))
                .thenThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "billing cancel failed"));

        service.createForAi(patientActor(100L, 100L),
                new AiCreateRegistrationRequest(null, 3001L, 501L), "ai-reg-key-8", "trace-ai-8");

        Registration persisted = persistedRegistration();
        assertThat(persisted.getCompensationStatus()).isEqualTo("PENDING");
        assertThat(persisted.getCompensationAction()).isEqualTo("CANCEL_UNPAID_CHARGE_BILL");
        assertThat(persisted.getCompensationContext()).contains("900");
        verify(catalogServiceClient, never()).releaseSchedule(any(), any(), any(), anyString());
    }

    private void stubHappyPath() {
        when(patientServiceClient.validatePreConsultationBindable(eq(501L), eq(100L), anyString()))
                .thenReturn(new PatientServiceClient.PreConsultationBindableCheck(501L, 100L, true, null, null));
        when(registrationRepository.existsByPatientIdAndScheduleIdAndStatusNotIn(eq(100L), eq(3001L), any()))
                .thenReturn(false);
        when(catalogServiceClient.reserveSchedule(eq(3001L), any(), anyString()))
                .thenReturn(new ReserveCatalogScheduleResult(true, null, new CatalogScheduleSnapshot(
                        3001L, 30L, 33L, "李医生", 2L, "内科", LocalDate.of(2026, 12, 20), "09:00-09:30",
                        20, 19, new BigDecimal("15.00"), "AVAILABLE", 1L)));
        when(billingServiceClient.createRegistrationBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(7001L, "UNPAID", true));
    }

    private Registration persistedRegistration() {
        org.mockito.ArgumentCaptor<Registration> captor =
                org.mockito.ArgumentCaptor.forClass(Registration.class);
        verify(registrationRepository).save(captor.capture());
        return captor.getValue();
    }

    private InternalActorEnvelope patientActor(Long patientId, Long targetPatientId) {
        return new InternalActorEnvelope(10L, "PATIENT", null, patientId, targetPatientId, null, "default");
    }

}

package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentReadModel;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionRefundStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyReturnCompletedEventRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.prescription.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.pharmacy.PharmacyServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionAiReviewRecordRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionPaymentReadModelRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class PrescriptionApplicationServicePharmacyReturnCompletedTest {

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository =
            mock(PrescriptionAiReviewRecordRepository.class);
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository =
            mock(PrescriptionPaymentReadModelRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);

    private PrescriptionApplicationService service;

    @BeforeEach
    void setUp() {
        service = new PrescriptionApplicationService(
                prescriptionRepository,
                itemRepository,
                aiReviewRecordRepository,
                paymentReadModelRepository,
                inboxEventRepository,
                mock(PrescriptionOutboxEventPublisher.class),
                mock(PrescriptionOutboxDispatcher.class),
                mock(BillingServiceClient.class),
                mock(OutpatientServiceClient.class),
                mock(PharmacyServiceClient.class),
                mock(CatalogServiceClient.class),
                mock(AiSceneClient.class),
                mock(IdempotencyService.class),
                new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void applyPharmacyReturnCompletedWritesRefundedTerminalState() {
        Prescription prescription = prescription(111L);
        PrescriptionPaymentReadModel payment = paidReadModel(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByChargeBillId(111L)).thenReturn(Optional.of(payment));
        when(paymentReadModelRepository.findByPrescriptionId(10L)).thenReturn(Optional.of(payment));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(10L)).thenReturn(List.of());

        PrescriptionResponse response = service.applyPharmacyReturnCompleted(
                completedEvent("evt-pharmacy-return-1", 7L, 111L));

        assertThat(response.status()).isEqualTo(PrescriptionStatus.REFUNDED);
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.REFUNDED);
        assertThat(payment.getRefundStatus()).isEqualTo(PrescriptionRefundStatus.REFUNDED);
        assertThat(payment.getRefundedAmount()).isEqualByComparingTo("100.00");
        assertThat(payment.getChargeBillId()).isEqualTo(111L);
        assertThat(payment.getPaymentRecordId()).isEqualTo(601L);
        assertThat(payment.getRefundRecordId()).isEqualTo(701L);
        assertThat(payment.getRefundSourceEventId()).isEqualTo("evt-pharmacy-return-1");
        assertThat(payment.getRefundedAt()).isEqualTo(LocalDateTime.parse("2026-12-18T00:05:30"));
        ArgumentCaptor<InboxEvent> inboxCaptor = ArgumentCaptor.forClass(InboxEvent.class);
        verify(inboxEventRepository).save(inboxCaptor.capture());
        InboxEvent inbox = inboxCaptor.getValue();
        assertThat(inbox.getEventId()).isEqualTo("evt-pharmacy-return-1");
        assertThat(inbox.getEventType()).isEqualTo("PharmacyReturnCompletedEvent");
        assertThat(inbox.getHandlerName()).isEqualTo("prescription.apply-pharmacy-return-completed");
        assertThat(inbox.getSourceService()).isEqualTo("pharmacy-service");
        assertThat(inbox.getAggregateId()).isEqualTo("10");
    }

    @Test
    void applyPharmacyReturnCompletedIsIdempotentForDuplicateEventId() {
        Prescription prescription = prescription(111L);
        PrescriptionPaymentReadModel payment = paidReadModel(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPrescriptionId(10L)).thenReturn(Optional.of(payment));
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(true);
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(10L)).thenReturn(List.of());

        PrescriptionResponse response = service.applyPharmacyReturnCompleted(
                completedEvent("evt-pharmacy-return-dup", 7L, 111L));

        assertThat(response.status()).isEqualTo(PrescriptionStatus.PAID);
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.PAID);
        assertThat(payment.getRefundStatus()).isEqualTo(PrescriptionRefundStatus.NONE);
        assertThat(payment.getRefundedAmount()).isEqualByComparingTo("0");
        verify(inboxEventRepository, never()).save(any());
        verify(paymentReadModelRepository, never()).findByChargeBillId(any());
    }

    @Test
    void applyPharmacyReturnCompletedRejectsPatientMismatch() {
        Prescription prescription = prescription(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.applyPharmacyReturnCompleted(
                completedEvent("evt-patient-mismatch", 8L, 111L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("patientId")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(inboxEventRepository, never()).save(any());
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.PAID);
    }

    @Test
    void applyPharmacyReturnCompletedRejectsChargeBillMismatch() {
        Prescription prescription = prescription(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.applyPharmacyReturnCompleted(
                completedEvent("evt-charge-mismatch", 7L, 999L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("chargeBillId")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(inboxEventRepository, never()).save(any());
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.PAID);
    }

    private ApplyPharmacyReturnCompletedEventRequest completedEvent(String eventId, Long patientId,
            Long chargeBillId) {
        return new ApplyPharmacyReturnCompletedEventRequest(
                eventId,
                10L,
                patientId,
                chargeBillId,
                501L,
                701L,
                601L,
                LocalDateTime.parse("2026-12-18T00:05:30"),
                "refund-evt-1",
                "trace-" + eventId);
    }

    private Prescription prescription(Long chargeBillId) {
        Prescription prescription = new Prescription();
        ReflectionTestUtils.setField(prescription, "id", 10L);
        ReflectionTestUtils.setField(prescription, "version", 0L);
        prescription.setPrescriptionNo("RXTEST");
        prescription.setStatus(PrescriptionStatus.PAID);
        prescription.setVisitCaseId(30L);
        prescription.setRegistrationId(40L);
        prescription.setPatientId(7L);
        prescription.setDoctorStaffId(41L);
        prescription.setDepartmentId(11L);
        prescription.setTotalAmount(new BigDecimal("100.00"));
        prescription.setChargeBillId(chargeBillId);
        return prescription;
    }

    private PrescriptionPaymentReadModel paidReadModel(Long chargeBillId) {
        PrescriptionPaymentReadModel payment = new PrescriptionPaymentReadModel();
        payment.setPrescriptionId(10L);
        payment.setChargeBillId(chargeBillId);
        payment.setPaymentRecordId(601L);
        payment.setPaymentStatus(PrescriptionPaymentStatus.PAID);
        payment.setPaidAmount(new BigDecimal("100.00"));
        payment.setRefundStatus(PrescriptionRefundStatus.NONE);
        payment.setRefundedAmount(BigDecimal.ZERO);
        return payment;
    }
}

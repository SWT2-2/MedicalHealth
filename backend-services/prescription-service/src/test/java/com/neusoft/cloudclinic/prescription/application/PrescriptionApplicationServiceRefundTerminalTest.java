package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentReadModel;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionRefundStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ApplyRefundTerminalEventRequest;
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
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PrescriptionApplicationServiceRefundTerminalTest {

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository =
            mock(PrescriptionAiReviewRecordRepository.class);
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository =
            mock(PrescriptionPaymentReadModelRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final PrescriptionOutboxEventPublisher outboxEventPublisher = mock(PrescriptionOutboxEventPublisher.class);
    private final PharmacyServiceClient pharmacyServiceClient = mock(PharmacyServiceClient.class);

    private PrescriptionApplicationService service;

    @BeforeEach
    void setUp() {
        service = new PrescriptionApplicationService(
                prescriptionRepository,
                itemRepository,
                aiReviewRecordRepository,
                paymentReadModelRepository,
                inboxEventRepository,
                outboxEventPublisher,
                mock(PrescriptionOutboxDispatcher.class),
                mock(BillingServiceClient.class),
                mock(OutpatientServiceClient.class),
                pharmacyServiceClient,
                mock(CatalogServiceClient.class),
                mock(AiSceneClient.class),
                mock(IdempotencyService.class),
                new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void applyRefundTerminalRejectsChargeBillMismatch() {
        Prescription prescription = prescription(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));

        ApplyRefundTerminalEventRequest request = refundEvent("evt-mismatch", 999L);

        assertThatThrownBy(() -> service.applyRefundTerminal(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("chargeBillId")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(inboxEventRepository, never()).save(any());
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
        verify(pharmacyServiceClient, never()).cancelDispense(any(), any(), any(), any());
    }

    @Test
    void applyRefundTerminalAcceptsMatchingChargeBillAndCompletesRefund() {
        Prescription prescription = prescription(111L);
        PrescriptionPaymentReadModel payment = paidReadModel(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByChargeBillId(111L)).thenReturn(Optional.of(payment));
        when(paymentReadModelRepository.findByPrescriptionId(10L)).thenReturn(Optional.of(payment));
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(false);
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(10L)).thenReturn(List.of());
        when(pharmacyServiceClient.cancelDispense(eq(10L), anyString(), eq(501L), anyString()))
                .thenReturn(new PharmacyServiceClient.CancelDispenseOutcome(true, false, false, "CANCELLED", "ok"));

        ApplyRefundTerminalEventRequest request = refundEvent("evt-match", 111L);
        PrescriptionResponse response = service.applyRefundTerminal(request);

        assertThat(response.status()).isEqualTo(PrescriptionStatus.REFUNDED);
        assertThat(response.chargeBillId()).isEqualTo(111L);
        assertThat(payment.getRefundStatus()).isEqualTo(PrescriptionRefundStatus.REFUNDED);
        assertThat(payment.getRefundedAmount()).isEqualByComparingTo("100.00");
        verify(inboxEventRepository).save(any());
        verify(outboxEventPublisher).publish(eq("PrescriptionRefundCompletedEvent"), eq("Prescription"),
                eq(10L), any(), eq("prescription.refund.completed.v1"), any());
        verify(pharmacyServiceClient).cancelDispense(eq(10L), anyString(), eq(501L), anyString());
    }

    @Test
    void applyRefundTerminalAllowsEventWhenPrescriptionHasNoBinding() {
        Prescription prescription = prescription(null);
        PrescriptionPaymentReadModel payment = paidReadModel(111L);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByChargeBillId(111L)).thenReturn(Optional.of(payment));
        when(paymentReadModelRepository.findByPrescriptionId(10L)).thenReturn(Optional.of(payment));
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(false);
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(10L)).thenReturn(List.of());
        when(pharmacyServiceClient.cancelDispense(eq(10L), anyString(), eq(501L), anyString()))
                .thenReturn(new PharmacyServiceClient.CancelDispenseOutcome(true, false, false, "CANCELLED", "ok"));

        PrescriptionResponse response = service.applyRefundTerminal(refundEvent("evt-unbound", 111L));

        assertThat(response.status()).isEqualTo(PrescriptionStatus.REFUNDED);
        assertThat(payment.getRefundStatus()).isEqualTo(PrescriptionRefundStatus.REFUNDED);
        verify(outboxEventPublisher).publish(eq("PrescriptionRefundCompletedEvent"), eq("Prescription"),
                eq(10L), any(), eq("prescription.refund.completed.v1"), any());
    }

    private ApplyRefundTerminalEventRequest refundEvent(String eventId, Long chargeBillId) {
        return new ApplyRefundTerminalEventRequest(
                eventId,
                "RefundSucceededEvent",
                501L,
                chargeBillId,
                601L,
                "PRESCRIPTION",
                10L,
                7L,
                new BigDecimal("100.00"),
                "SUCCEEDED",
                "billing-service",
                eventId,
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

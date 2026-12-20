package com.neusoft.cloudclinic.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.PaymentRecord;
import com.neusoft.cloudclinic.billing.domain.RefundRecord;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
import com.neusoft.cloudclinic.billing.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.billing.dto.PayChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.PaymentResponse;
import com.neusoft.cloudclinic.billing.dto.RejectRefundRequest;
import com.neusoft.cloudclinic.billing.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.billing.repository.ChargeBillRepository;
import com.neusoft.cloudclinic.billing.repository.ChargeItemRepository;
import com.neusoft.cloudclinic.billing.repository.InvoiceRecordRepository;
import com.neusoft.cloudclinic.billing.repository.PaymentRecordRepository;
import com.neusoft.cloudclinic.billing.repository.RefundRecordRepository;
import com.neusoft.cloudclinic.billing.repository.SettlementRecordRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DEF-003: a newly created unpaid bill must immediately block archiving, while payment/cancel and
 * refund terminal transitions may only mark the visit case paid after no unpaid bill remains.
 */
class BillingArchiveReadinessGateTest {

    private final ChargeBillRepository chargeBillRepository = mock(ChargeBillRepository.class);
    private final ChargeItemRepository chargeItemRepository = mock(ChargeItemRepository.class);
    private final PaymentRecordRepository paymentRecordRepository = mock(PaymentRecordRepository.class);
    private final RefundRecordRepository refundRecordRepository = mock(RefundRecordRepository.class);
    private final InvoiceRecordRepository invoiceRecordRepository = mock(InvoiceRecordRepository.class);
    private final SettlementRecordRepository settlementRecordRepository = mock(SettlementRecordRepository.class);
    private final BillingOutboxEventPublisher outboxEventPublisher = mock(BillingOutboxEventPublisher.class);
    private final BillingOutboxDispatcher outboxDispatcher = mock(BillingOutboxDispatcher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);

    private BillingApplicationService service;

    @BeforeEach
    void setUp() {
        service = new BillingApplicationService(chargeBillRepository, chargeItemRepository,
                paymentRecordRepository, refundRecordRepository, invoiceRecordRepository,
                settlementRecordRepository, outboxEventPublisher, outboxDispatcher, idempotencyService,
                archiveReadinessClient);
        when(chargeBillRepository.save(any(ChargeBill.class))).thenAnswer(invocation -> {
            ChargeBill bill = invocation.getArgument(0);
            ReflectionTestUtils.setField(bill, "id", 9001L);
            return bill;
        });
        when(chargeItemRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentRecordRepository.save(any(PaymentRecord.class))).thenAnswer(invocation -> {
            PaymentRecord payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 7001L);
            return payment;
        });
        doAnswer(invocation -> ((Supplier<?>) invocation.getArgument(5)).get())
                .when(idempotencyService)
                .execute(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void creatingUnpaidBillWithVisitCaseReportsPaymentIncomplete() {
        when(chargeBillRepository.findByBusinessTypeAndBusinessId(BillingBusinessType.EXAMINATION, 42L))
                .thenReturn(Optional.empty());
        CreateChargeBillRequest request = new CreateChargeBillRequest("EXAMINATION", 42L, 7L,
                new BigDecimal("100.00"), "胸部CT平扫", null, 5001L, null, 501L, 77L, null, 1L,
                "影像科", null);

        CreateChargeBillResult result = service.createChargeBill(request, "medical-tech-service");

        assertThat(result.created()).isTrue();
        ArgumentCaptor<ChargeBill> billCaptor = ArgumentCaptor.forClass(ChargeBill.class);
        verify(archiveReadinessClient).markPaymentPending(billCaptor.capture(), org.mockito.ArgumentMatchers.isNull());
        assertThat(billCaptor.getValue().getVisitCaseId()).isEqualTo(5001L);
        assertThat(billCaptor.getValue().getStatus()).isEqualTo(ChargeBillStatus.UNPAID);
        verify(archiveReadinessClient, never()).markPaymentCompleted(any(), any(), any());
    }

    @Test
    void payingOneOfTwoUnpaidBillsNeverReportsVisitPaymentCompleted() {
        ChargeBill bill = bill(8L, 5001L, ChargeBillStatus.UNPAID);
        when(chargeBillRepository.findById(8L)).thenReturn(Optional.of(bill));
        when(chargeBillRepository.existsByVisitCaseIdAndStatus(5001L, ChargeBillStatus.UNPAID)).thenReturn(true);

        PaymentResponse response = service.pay(8L,
                new PayChargeBillRequest("MOCK_PAY", "CASHIER", "trace-pay-1"), "idem-pay-1");

        assertThat(response.paymentRecordId()).isEqualTo(7001L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(archiveReadinessClient, never()).markPaymentCompleted(any(), any(), any());
    }

    @Test
    void payingLastUnpaidBillReportsVisitPaymentCompleted() {
        ChargeBill bill = bill(8L, 5001L, ChargeBillStatus.UNPAID);
        when(chargeBillRepository.findById(8L)).thenReturn(Optional.of(bill));
        when(chargeBillRepository.existsByVisitCaseIdAndStatus(5001L, ChargeBillStatus.UNPAID)).thenReturn(false);

        service.pay(8L, new PayChargeBillRequest("MOCK_PAY", "CASHIER", "trace-pay-2"), "idem-pay-2");

        verify(archiveReadinessClient).markPaymentCompleted(bill, 7001L, "trace-pay-2");
    }

    @Test
    void cancellingLastUnpaidBillReportsVisitPaymentCompleted() {
        ChargeBill bill = bill(9L, 5001L, ChargeBillStatus.UNPAID);
        when(chargeBillRepository.findById(9L)).thenReturn(Optional.of(bill));
        when(chargeBillRepository.existsByVisitCaseIdAndStatus(5001L, ChargeBillStatus.UNPAID)).thenReturn(false);

        CancelChargeBillResult result = service.cancelUnpaidChargeBill(9L, "患者取消检查");

        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.CANCELLED);
        verify(archiveReadinessClient).markPaymentCompleted(bill, null, null);
    }

    @Test
    void rejectedRefundRechecksUnpaidBillsBeforeReportingVisitPaymentCompleted() {
        ChargeBill bill = bill(8L, 5001L, ChargeBillStatus.PAID);
        RefundRecord refund = new RefundRecord();
        ReflectionTestUtils.setField(refund, "id", 501L);
        refund.setRefundNo("RF501");
        refund.setChargeBillId(8L);
        refund.setBusinessType(BillingBusinessType.EXAMINATION);
        refund.setBusinessId(42L);
        refund.setPatientId(7L);
        refund.setAmount(new BigDecimal("100.00"));
        refund.setStatus(RefundStatus.APPLIED);
        when(refundRecordRepository.findById(501L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(8L)).thenReturn(Optional.of(bill));
        when(chargeBillRepository.existsByVisitCaseIdAndStatus(5001L, ChargeBillStatus.UNPAID)).thenReturn(false);

        service.rejectRefund(501L, new RejectRefundRequest("资料不足", "9001"), "idem-reject-1");

        verify(archiveReadinessClient).markRefundTerminal(bill, null);
        verify(archiveReadinessClient).markPaymentCompleted(bill, null, null);
    }

    private ChargeBill bill(Long id, Long visitCaseId, ChargeBillStatus status) {
        ChargeBill bill = new ChargeBill();
        ReflectionTestUtils.setField(bill, "id", id);
        ReflectionTestUtils.setField(bill, "version", 0L);
        bill.setBillNo("BILL" + id);
        bill.setBusinessType(BillingBusinessType.EXAMINATION);
        bill.setBusinessId(42L);
        bill.setPatientId(7L);
        bill.setTotalAmount(new BigDecimal("100.00"));
        bill.setPaidAmount(status == ChargeBillStatus.UNPAID ? BigDecimal.ZERO : new BigDecimal("100.00"));
        bill.setRefundedAmount(BigDecimal.ZERO);
        bill.setStatus(status);
        bill.setVisitCaseId(visitCaseId);
        bill.setDoctorStaffId(77L);
        return bill;
    }
}

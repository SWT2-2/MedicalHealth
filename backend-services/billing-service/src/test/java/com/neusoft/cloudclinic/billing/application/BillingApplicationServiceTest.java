package com.neusoft.cloudclinic.billing.application;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.ChargeItem;
import com.neusoft.cloudclinic.billing.domain.InvoiceRecord;
import com.neusoft.cloudclinic.billing.domain.InvoiceStatus;
import com.neusoft.cloudclinic.billing.domain.PaymentRecord;
import com.neusoft.cloudclinic.billing.domain.RefundRecord;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
import com.neusoft.cloudclinic.billing.domain.SettlementRecord;
import com.neusoft.cloudclinic.billing.domain.SettlementStatus;
import com.neusoft.cloudclinic.billing.dto.ApplyRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ApproveRefundRequest;
import com.neusoft.cloudclinic.billing.dto.CloseRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementAdjustmentRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.CreateSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.ExportSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.IssueInvoiceRequest;
import com.neusoft.cloudclinic.billing.dto.RejectRefundRequest;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.PayChargeBillRequest;
import com.neusoft.cloudclinic.billing.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.billing.repository.ChargeBillRepository;
import com.neusoft.cloudclinic.billing.repository.ChargeItemRepository;
import com.neusoft.cloudclinic.billing.repository.InvoiceRecordRepository;
import com.neusoft.cloudclinic.billing.repository.PaymentRecordRepository;
import com.neusoft.cloudclinic.billing.repository.RefundRecordRepository;
import com.neusoft.cloudclinic.billing.repository.SettlementRecordRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BillingApplicationServiceTest {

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
    private final BillingApplicationService service = new BillingApplicationService(chargeBillRepository,
            chargeItemRepository, paymentRecordRepository, refundRecordRepository, invoiceRecordRepository,
            settlementRecordRepository, outboxEventPublisher, outboxDispatcher, idempotencyService,
            archiveReadinessClient);

    BillingApplicationServiceTest() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
    }

    @Test
    void createChargeBillCreatesBillItemAndOutboxEvent() {
        when(chargeBillRepository.findByBusinessTypeAndBusinessId(BillingBusinessType.REGISTRATION, 10L))
                .thenReturn(Optional.empty());
        when(chargeBillRepository.save(any(ChargeBill.class))).thenAnswer(invocation -> {
            ChargeBill bill = invocation.getArgument(0);
            ReflectionTestUtils.setField(bill, "id", 99L);
            return bill;
        });
        when(chargeItemRepository.save(any(ChargeItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.createChargeBill(request(), "registration-service");

        assertThat(result.chargeBillId()).isEqualTo(99L);
        assertThat(result.status()).isEqualTo("UNPAID");
        assertThat(result.created()).isTrue();
        verify(chargeItemRepository).save(any(ChargeItem.class));
        verify(outboxEventPublisher).publish(eq("ChargeBillCreatedEvent"), eq("ChargeBill"), eq(99L),
                any(), eq("billing.charge-bill.created.v1"), eq("REGISTRATION"), any());
    }

    @Test
    void createChargeBillIsIdempotentByBusinessKey() {
        ChargeBill existing = unpaidBill();
        ReflectionTestUtils.setField(existing, "id", 99L);
        when(chargeBillRepository.findByBusinessTypeAndBusinessId(BillingBusinessType.REGISTRATION, 10L))
                .thenReturn(Optional.of(existing));

        var result = service.createChargeBill(request(), "registration-service");

        assertThat(result.chargeBillId()).isEqualTo(99L);
        assertThat(result.created()).isFalse();
    }

    @Test
    void payMarksBillPaidCreatesPaymentAndPublishesPaymentSucceeded() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.save(any(PaymentRecord.class))).thenAnswer(invocation -> {
            PaymentRecord payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 100L);
            return payment;
        });

        var response = service.pay(99L, new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay");

        assertThat(response.paymentRecordId()).isEqualTo(100L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        assertThat(bill.getPaidAmount()).isEqualByComparingTo("20.00");
        verify(outboxEventPublisher).publish(eq("PaymentSucceededEvent"), eq("PaymentRecord"), eq(100L),
                any(), eq("billing.payment.succeeded.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void payRejectsAlreadyPaidBill() {
        ChargeBill bill = unpaidBill();
        bill.setStatus(ChargeBillStatus.PAID);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.pay(99L, new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void listForCurrentPatientUsesPatientIdFromCurrentUser() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findByPatientIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(bill));

        var result = service.listForCurrentPatient(patientUser(7L));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).patientId()).isEqualTo(7L);
        verify(chargeBillRepository).findByPatientIdOrderByCreatedAtDesc(7L);
    }

    @Test
    void listForCurrentPatientLetsCashierQueryAllBills() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(bill));

        var result = service.listForCurrentPatient(billingOperator("CASHIER", 1001L));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo(99L);
        verify(chargeBillRepository).findAllByOrderByCreatedAtDesc();
        verify(chargeBillRepository, never()).findByPatientIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listForCurrentPatientRejectsNonPatientRole() {
        assertThatThrownBy(() -> service.listForCurrentPatient(staffUserWithPatientId("DOCTOR", 7L)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findByPatientIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listForCurrentPatientRejectsMissingPatientId() {
        assertThatThrownBy(() -> service.listForCurrentPatient(patientUser(null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(chargeBillRepository);
    }

    @Test
    void listForCurrentPatientRejectsNullCurrentUser() {
        assertThatThrownBy(() -> service.listForCurrentPatient(null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(chargeBillRepository);
    }

    @Test
    void getForCurrentPatientReturnsOwnBill() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var result = service.getForCurrentPatient(patientUser(7L), 99L);

        assertThat(result.id()).isEqualTo(99L);
        assertThat(result.patientId()).isEqualTo(7L);
    }

    @Test
    void getForCurrentPatientLetsCashierReadAnyBill() {
        ChargeBill bill = unpaidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var result = service.getForCurrentPatient(billingOperator("CASHIER", 1001L), 99L);

        assertThat(result.id()).isEqualTo(99L);
        assertThat(result.patientId()).isEqualTo(8L);
    }

    @Test
    void getForCurrentPatientReturnsNotFoundForMissingBill() {
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getForCurrentPatient(patientUser(7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void getForCurrentPatientRejectsMissingPatientIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.getForCurrentPatient(patientUser(null), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
    }

    @Test
    void getForCurrentPatientRejectsNonPatientRoleBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.getForCurrentPatient(staffUserWithPatientId("DOCTOR", 7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
    }

    @Test
    void getForCurrentPatientRejectsOtherPatientBill() {
        ChargeBill bill = unpaidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.getForCurrentPatient(patientUser(7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void payForCurrentPatientPaysOwnBillAndPublishesPaymentSucceeded() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.save(any(PaymentRecord.class))).thenAnswer(invocation -> {
            PaymentRecord payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 100L);
            return payment;
        });

        var response = service.payForCurrentPatient(patientUser(7L), 99L,
                new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay");

        assertThat(response.paymentRecordId()).isEqualTo(100L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(outboxEventPublisher).publish(eq("PaymentSucceededEvent"), eq("PaymentRecord"), eq(100L),
                any(), eq("billing.payment.succeeded.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void payForCurrentPatientLetsCashierCollectAnyBill() {
        ChargeBill bill = unpaidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.save(any(PaymentRecord.class))).thenAnswer(invocation -> {
            PaymentRecord payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 100L);
            return payment;
        });

        var response = service.payForCurrentPatient(billingOperator("CASHIER", 1001L), 99L,
                new PayChargeBillRequest("MOCK_PAY", "cashier", "trace"), "idem-pay-cashier");

        assertThat(response.paymentRecordId()).isEqualTo(100L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(paymentRecordRepository).save(any(PaymentRecord.class));
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void payForCurrentPatientRejectsOtherPatientBillWithoutPaymentOrOutbox() {
        ChargeBill bill = unpaidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.payForCurrentPatient(patientUser(7L), 99L,
                new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(paymentRecordRepository, never()).save(any(PaymentRecord.class));
        verify(outboxEventPublisher, never()).publish(eq("PaymentSucceededEvent"), any(), any(), any(), any(),
                any(), any());
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.UNPAID);
    }

    @Test
    void payForCurrentPatientRejectsNonPatientBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.payForCurrentPatient(staffUserWithPatientId("DOCTOR", 7L), 99L,
                new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(paymentRecordRepository, never()).save(any(PaymentRecord.class));
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void payForCurrentPatientRejectsMissingPatientIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.payForCurrentPatient(patientUser(null), 99L,
                new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(paymentRecordRepository, never()).save(any(PaymentRecord.class));
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void payForCurrentPatientRejectsAlreadyPaidOwnBill() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.payForCurrentPatient(patientUser(7L), 99L,
                new PayChargeBillRequest("MOCK_PAY", "patient", "trace"), "idem-pay"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(paymentRecordRepository, never()).save(any(PaymentRecord.class));
        verify(outboxEventPublisher, never()).publish(eq("PaymentSucceededEvent"), any(), any(), any(), any(),
                any(), any());
    }

    @Test
    void refundCanSucceedRejectOrManuallyCloseAndPublishesEvents() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        PaymentRecord payment = payment(100L, 99L, "20.00");
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.findFirstByChargeBillIdOrderByPaidAtDesc(99L)).thenReturn(Optional.of(payment));
        when(refundRecordRepository.findFirstByChargeBillIdAndStatusIn(eq(99L), any())).thenReturn(Optional.empty());
        when(refundRecordRepository.save(any(RefundRecord.class))).thenAnswer(invocation -> {
            RefundRecord refund = invocation.getArgument(0);
            ReflectionTestUtils.setField(refund, "id", 201L);
            ReflectionTestUtils.setField(refund, "version", 0L);
            return refund;
        });

        var applied = service.applyRefund(99L, new ApplyRefundRequest(new BigDecimal("20.00"), "退费", "cashier", null, null));
        assertThat(applied.status()).isEqualTo(RefundStatus.APPLIED);
        verify(outboxEventPublisher).publish(eq("RefundAppliedEvent"), eq("RefundRecord"), eq(201L),
                eq(0L), eq("billing.refund.applied.v1"), eq("REGISTRATION"), any());

        RefundRecord refund = refund(201L, 99L, RefundStatus.APPLIED, "20.00");
        when(refundRecordRepository.findById(201L)).thenReturn(Optional.of(refund));
        var succeeded = service.approveRefund(201L, new ApproveRefundRequest("cashier", "ok", false));
        assertThat(succeeded.status()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.REFUNDED);
        verify(outboxEventPublisher).publish(eq("RefundSucceededEvent"), eq("RefundRecord"), eq(201L),
                eq(0L), eq("billing.refund.succeeded.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();

        RefundRecord rejected = refund(202L, 99L, RefundStatus.APPLIED, "1.00");
        ReflectionTestUtils.setField(rejected, "version", 0L);
        when(refundRecordRepository.findById(202L)).thenReturn(Optional.of(rejected));
        assertThat(service.rejectRefund(202L, new RejectRefundRequest("资料不符", "cashier")).status())
                .isEqualTo(RefundStatus.REJECTED);
        verify(outboxEventPublisher).publish(eq("RefundRejectedEvent"), eq("RefundRecord"), eq(202L),
                eq(0L), eq("billing.refund.rejected.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();

        RefundRecord failed = refund(203L, 99L, RefundStatus.FAILED, "1.00");
        ReflectionTestUtils.setField(failed, "version", 0L);
        when(refundRecordRepository.findById(203L)).thenReturn(Optional.of(failed));
        assertThat(service.closeFailedRefund(203L, new CloseRefundRequest("线下处理", "cashier", true)).status())
                .isEqualTo(RefundStatus.MANUAL_CLOSED);
        verify(outboxEventPublisher).publish(eq("RefundManuallyClosedEvent"), eq("RefundRecord"), eq(203L),
                eq(0L), eq("billing.refund.manually-closed.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher, times(2)).dispatchNewEvents();
    }

    @Test
    void approveRefundForOperatorAllowsCashierUsesCurrentAccountIdAndPublishesEvent() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(201L, 99L, RefundStatus.APPLIED, "5.00");
        when(refundRecordRepository.findById(201L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var response = service.approveRefundForOperator(billingOperator("CASHIER", 1001L), 201L,
                new ApproveRefundRequest("client", "ok", false));

        assertThat(response.status()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(refund.getOperatorId()).isEqualTo("1001");
        assertThat(bill.getRefundedAmount()).isEqualByComparingTo("5.00");
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(outboxEventPublisher).publish(eq("RefundSucceededEvent"), eq("RefundRecord"), eq(201L),
                eq(0L), eq("billing.refund.succeeded.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void approveRefundForOperatorAllowsAdminAndUsesCurrentAccountId() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(201L, 99L, RefundStatus.PROCESSING, "20.00");
        when(refundRecordRepository.findById(201L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        service.approveRefundForOperator(billingOperator("ADMIN", 1002L), 201L,
                new ApproveRefundRequest("client", "ok", false));

        assertThat(refund.getStatus()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(refund.getOperatorId()).isEqualTo("1002");
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.REFUNDED);
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void approveRefundForOperatorSimulateFailureUsesCurrentAccountIdWithoutOutbox() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(201L, 99L, RefundStatus.APPLIED, "5.00");
        when(refundRecordRepository.findById(201L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var response = service.approveRefundForOperator(billingOperator("CASHIER", 1001L), 201L,
                new ApproveRefundRequest("client", "fail", true));

        assertThat(response.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(refund.getOperatorId()).isEqualTo("1001");
        assertThat(refund.getProcessedAt()).isNotNull();
        assertThat(bill.getRefundedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        verify(outboxEventPublisher, never()).publish(eq("RefundSucceededEvent"), any(), any(), any(), any(),
                any(), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void rejectRefundForOperatorUsesCurrentAccountIdAndPublishesEvent() {
        ChargeBill bill = paidBill();
        bill.setStatus(ChargeBillStatus.REFUNDING);
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(202L, 99L, RefundStatus.APPLIED, "5.00");
        when(refundRecordRepository.findById(202L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var response = service.rejectRefundForOperator(billingOperator("CASHIER", 1001L), 202L,
                new RejectRefundRequest("资料不符", "client"));

        assertThat(response.status()).isEqualTo(RefundStatus.REJECTED);
        assertThat(refund.getRejectReason()).isEqualTo("资料不符");
        assertThat(refund.getOperatorId()).isEqualTo("1001");
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(outboxEventPublisher).publish(eq("RefundRejectedEvent"), eq("RefundRecord"), eq(202L),
                eq(0L), eq("billing.refund.rejected.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher, never()).dispatchNewEvents();
    }

    @Test
    void closeFailedRefundForOperatorUsesCurrentAccountIdAndPublishesEvent() {
        ChargeBill bill = paidBill();
        bill.setStatus(ChargeBillStatus.REFUNDING);
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(203L, 99L, RefundStatus.FAILED, "5.00");
        when(refundRecordRepository.findById(203L)).thenReturn(Optional.of(refund));
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        var response = service.closeFailedRefundForOperator(billingOperator("ADMIN", 1002L), 203L,
                new CloseRefundRequest("线下处理", "client", true));

        assertThat(response.status()).isEqualTo(RefundStatus.MANUAL_CLOSED);
        assertThat(refund.getManualCloseReason()).isEqualTo("线下处理");
        assertThat(refund.getAllowArchive()).isTrue();
        assertThat(refund.getOperatorId()).isEqualTo("1002");
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
        verify(outboxEventPublisher).publish(eq("RefundManuallyClosedEvent"), eq("RefundRecord"), eq(203L),
                eq(0L), eq("billing.refund.manually-closed.v1"), eq("REGISTRATION"), any());
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void approveRefundForOperatorRejectsNullCurrentUserBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.approveRefundForOperator(null, 201L,
                new ApproveRefundRequest("client", "ok", false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void approveRefundForOperatorRejectsNonBillingRoleBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.approveRefundForOperator(userWithRole("PATIENT", 1001L), 201L,
                new ApproveRefundRequest("client", "ok", false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void approveRefundForOperatorRejectsWhenOnlyRolesContainBillingRoleBeforeRepositoryLookup() {
        CurrentUserInfo user = new CurrentUserInfo(1001L, "PATIENT", Set.of("PATIENT", "CASHIER"), null,
                10L, null, null, "default", 0L, 0L);

        assertThatThrownBy(() -> service.approveRefundForOperator(user, 201L,
                new ApproveRefundRequest("client", "ok", false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void approveRefundForOperatorRejectsMissingAccountIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.approveRefundForOperator(billingOperator("CASHIER", null), 201L,
                new ApproveRefundRequest("client", "ok", false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void rejectRefundForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.rejectRefundForOperator(userWithRole("DOCTOR", 1001L), 202L,
                new RejectRefundRequest("资料不符", "client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void closeFailedRefundForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.closeFailedRefundForOperator(billingOperator("CASHIER", null), 203L,
                new CloseRefundRequest("线下处理", "client", true)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findById(any());
        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void approveRefundForOperatorKeepsExistingStateConflictRules() {
        RefundRecord refund = refund(201L, 99L, RefundStatus.SUCCEEDED, "5.00");
        when(refundRecordRepository.findById(201L)).thenReturn(Optional.of(refund));

        assertThatThrownBy(() -> service.approveRefundForOperator(billingOperator("CASHIER", 1001L), 201L,
                new ApproveRefundRequest("client", "ok", false)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void rejectRefundForOperatorKeepsExistingStateConflictRules() {
        RefundRecord refund = refund(202L, 99L, RefundStatus.REJECTED, "5.00");
        when(refundRecordRepository.findById(202L)).thenReturn(Optional.of(refund));

        assertThatThrownBy(() -> service.rejectRefundForOperator(billingOperator("CASHIER", 1001L), 202L,
                new RejectRefundRequest("资料不符", "client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void closeFailedRefundForOperatorKeepsExistingFailedOnlyRule() {
        RefundRecord refund = refund(203L, 99L, RefundStatus.APPLIED, "5.00");
        when(refundRecordRepository.findById(203L)).thenReturn(Optional.of(refund));

        assertThatThrownBy(() -> service.closeFailedRefundForOperator(billingOperator("ADMIN", 1002L), 203L,
                new CloseRefundRequest("线下处理", "client", true)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void applyRefundForCurrentPatientCreatesRefundForOwnBillAndPublishesEvent() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        PaymentRecord payment = payment(100L, 99L, "20.00");
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.findFirstByChargeBillIdOrderByPaidAtDesc(99L)).thenReturn(Optional.of(payment));
        when(refundRecordRepository.findFirstByChargeBillIdAndStatusIn(eq(99L), any())).thenReturn(Optional.empty());
        when(refundRecordRepository.save(any(RefundRecord.class))).thenAnswer(invocation -> {
            RefundRecord refund = invocation.getArgument(0);
            ReflectionTestUtils.setField(refund, "id", 201L);
            ReflectionTestUtils.setField(refund, "version", 0L);
            return refund;
        });

        var response = service.applyRefundForCurrentPatient(patientUser(7L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null));

        assertThat(response.status()).isEqualTo(RefundStatus.APPLIED);
        assertThat(response.patientId()).isEqualTo(7L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.REFUNDING);
        verify(refundRecordRepository).save(argThat(refund ->
                refund.getChargeBillId().equals(99L)
                        && refund.getPatientId().equals(7L)
                        && refund.getAmount().compareTo(new BigDecimal("5.00")) == 0
                        && refund.getStatus() == RefundStatus.APPLIED));
        verify(outboxEventPublisher).publish(eq("RefundAppliedEvent"), eq("RefundRecord"), eq(201L),
                eq(0L), eq("billing.refund.applied.v1"), eq("REGISTRATION"), any());
    }

    @Test
    void applyRefundForCurrentPatientLetsCashierRefundAnyBill() {
        ChargeBill bill = paidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        PaymentRecord payment = payment(100L, 99L, "20.00");
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(paymentRecordRepository.findFirstByChargeBillIdOrderByPaidAtDesc(99L)).thenReturn(Optional.of(payment));
        when(refundRecordRepository.findFirstByChargeBillIdAndStatusIn(eq(99L), any())).thenReturn(Optional.empty());
        when(refundRecordRepository.save(any(RefundRecord.class))).thenAnswer(invocation -> {
            RefundRecord refund = invocation.getArgument(0);
            ReflectionTestUtils.setField(refund, "id", 201L);
            ReflectionTestUtils.setField(refund, "version", 0L);
            return refund;
        });

        var response = service.applyRefundForCurrentPatient(billingOperator("CASHIER", 1001L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "cashier", null, null));

        assertThat(response.status()).isEqualTo(RefundStatus.APPLIED);
        assertThat(response.patientId()).isEqualTo(8L);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.REFUNDING);
        verify(refundRecordRepository).save(any(RefundRecord.class));
    }

    @Test
    void applyRefundForCurrentPatientRejectsNullCurrentUserBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(null, 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(refundRecordRepository, paymentRecordRepository, outboxEventPublisher);
    }

    @Test
    void applyRefundForCurrentPatientRejectsNonPatientBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(staffUserWithPatientId("DOCTOR", 7L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(refundRecordRepository, paymentRecordRepository, outboxEventPublisher);
    }

    @Test
    void applyRefundForCurrentPatientRejectsMissingPatientIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(patientUser(null), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verifyNoInteractions(refundRecordRepository, paymentRecordRepository, outboxEventPublisher);
    }

    @Test
    void applyRefundForCurrentPatientReturnsNotFoundForMissingBill() {
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(patientUser(7L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        verifyNoInteractions(refundRecordRepository, paymentRecordRepository, outboxEventPublisher);
    }

    @Test
    void applyRefundForCurrentPatientRejectsOtherPatientBillWithoutRefundOrOutbox() {
        ChargeBill bill = paidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(patientUser(7L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(refundRecordRepository, paymentRecordRepository, outboxEventPublisher);
        assertThat(bill.getStatus()).isEqualTo(ChargeBillStatus.PAID);
    }

    @Test
    void applyRefundForCurrentPatientKeepsExistingRefundBusinessRulesForOwnBill() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(patientUser(7L), 99L,
                new ApplyRefundRequest(new BigDecimal("5.00"), "退费", "patient", null, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
        verifyNoInteractions(paymentRecordRepository, outboxEventPublisher);
    }

    @Test
    void listRefundsForCurrentPatientReturnsOwnBillRefunds() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        RefundRecord refund = refund(201L, 99L, RefundStatus.APPLIED, "5.00");
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(refundRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(99L)).thenReturn(List.of(refund));

        var result = service.listRefundsForCurrentPatient(patientUser(7L), 99L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).patientId()).isEqualTo(7L);
        var inOrder = inOrder(chargeBillRepository, refundRecordRepository);
        inOrder.verify(chargeBillRepository).findById(99L);
        inOrder.verify(refundRecordRepository).findByChargeBillIdOrderByCreatedAtDesc(99L);
    }

    @Test
    void listRefundsForCurrentPatientLetsCashierReadAnyBillRefunds() {
        RefundRecord refund = refund(201L, 99L, RefundStatus.APPLIED, "5.00");
        when(refundRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(99L)).thenReturn(List.of(refund));

        var result = service.listRefundsForCurrentPatient(billingOperator("CASHIER", 1001L), 99L);

        assertThat(result).hasSize(1);
        verify(refundRecordRepository).findByChargeBillIdOrderByCreatedAtDesc(99L);
        verify(chargeBillRepository, never()).findById(any());
    }

    @Test
    void listRefundsForCurrentPatientRejectsNullCurrentUserBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.listRefundsForCurrentPatient(null, 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(refundRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listRefundsForCurrentPatientRejectsNonPatientBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.listRefundsForCurrentPatient(staffUserWithPatientId("DOCTOR", 7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(refundRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listRefundsForCurrentPatientRejectsMissingPatientIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.listRefundsForCurrentPatient(patientUser(null), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(refundRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listRefundsForCurrentPatientReturnsNotFoundForMissingBill() {
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listRefundsForCurrentPatient(patientUser(7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        verify(refundRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void listRefundsForCurrentPatientRejectsOtherPatientBillWithoutRefundLookup() {
        ChargeBill bill = paidBill();
        bill.setPatientId(8L);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.listRefundsForCurrentPatient(patientUser(7L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(refundRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void issueInvoiceForOperatorAllowsCashierAndCreatesInvoice() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(invoiceRecordRepository.findFirstByChargeBillIdAndStatus(99L, InvoiceStatus.ISSUED))
                .thenReturn(Optional.empty());
        when(invoiceRecordRepository.save(any(InvoiceRecord.class))).thenAnswer(invocation -> {
            InvoiceRecord invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 301L);
            ReflectionTestUtils.setField(invoice, "version", 0L);
            return invoice;
        });

        var response = service.issueInvoiceForOperator(billingOperator("CASHIER", 1001L), 99L,
                new IssueInvoiceRequest("client"));

        assertThat(response.chargeBillId()).isEqualTo(99L);
        assertThat(response.printedCount()).isEqualTo(1);
        verify(chargeBillRepository).findById(99L);
        verify(invoiceRecordRepository).findFirstByChargeBillIdAndStatus(99L, InvoiceStatus.ISSUED);
        verify(invoiceRecordRepository).save(argThat(invoice ->
                invoice.getChargeBillId().equals(99L)
                        && invoice.getStatus() == InvoiceStatus.ISSUED
                        && invoice.getPrintedCount() == 1
                        && invoice.getLastPrintedAt() != null));
    }

    @Test
    void issueInvoiceForOperatorAllowsAdminAndReturnsExistingInvoice() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        InvoiceRecord existing = issuedInvoice(301L, 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(invoiceRecordRepository.findFirstByChargeBillIdAndStatus(99L, InvoiceStatus.ISSUED))
                .thenReturn(Optional.of(existing));

        var response = service.issueInvoiceForOperator(billingOperator("ADMIN", 1002L), 99L,
                new IssueInvoiceRequest("client"));

        assertThat(response.id()).isEqualTo(301L);
        assertThat(response.chargeBillId()).isEqualTo(99L);
        verify(invoiceRecordRepository, never()).save(any(InvoiceRecord.class));
    }

    @Test
    void listInvoicesForOperatorAllowsCashierAndReturnsInvoices() {
        InvoiceRecord invoice = issuedInvoice(301L, 99L);
        when(invoiceRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(99L)).thenReturn(List.of(invoice));

        var result = service.listInvoicesForOperator(billingOperator("CASHIER", 1001L), 99L);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo(301L);
        verify(invoiceRecordRepository).findByChargeBillIdOrderByCreatedAtDesc(99L);
    }

    @Test
    void reprintInvoiceForOperatorAllowsCashierAndUpdatesPrintFields() {
        InvoiceRecord invoice = issuedInvoice(301L, 99L);
        LocalDateTime previousPrintedAt = invoice.getLastPrintedAt();
        when(invoiceRecordRepository.findById(301L)).thenReturn(Optional.of(invoice));

        var response = service.reprintInvoiceForOperator(billingOperator("CASHIER", 1001L), 301L);

        assertThat(response.printedCount()).isEqualTo(2);
        assertThat(invoice.getPrintedCount()).isEqualTo(2);
        assertThat(invoice.getLastPrintedAt()).isNotNull();
        assertThat(invoice.getLastPrintedAt()).isAfterOrEqualTo(previousPrintedAt);
    }

    @Test
    void issueInvoiceForOperatorRejectsNullCurrentUserBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.issueInvoiceForOperator(null, 99L, new IssueInvoiceRequest("client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(invoiceRecordRepository, never()).findFirstByChargeBillIdAndStatus(any(), any());
        verify(invoiceRecordRepository, never()).save(any(InvoiceRecord.class));
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void issueInvoiceForOperatorRejectsNonBillingRoleBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.issueInvoiceForOperator(userWithRole("PATIENT", 1001L), 99L,
                new IssueInvoiceRequest("client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(invoiceRecordRepository, never()).findFirstByChargeBillIdAndStatus(any(), any());
        verify(invoiceRecordRepository, never()).save(any(InvoiceRecord.class));
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void issueInvoiceForOperatorRejectsMissingAccountIdBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.issueInvoiceForOperator(billingOperator("CASHIER", null), 99L,
                new IssueInvoiceRequest("client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(chargeBillRepository, never()).findById(any());
        verify(invoiceRecordRepository, never()).findFirstByChargeBillIdAndStatus(any(), any());
        verify(invoiceRecordRepository, never()).save(any(InvoiceRecord.class));
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void listInvoicesForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.listInvoicesForOperator(userWithRole("DOCTOR", 1001L), 99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(invoiceRecordRepository, never()).findByChargeBillIdOrderByCreatedAtDesc(any());
    }

    @Test
    void reprintInvoiceForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.reprintInvoiceForOperator(billingOperator("CASHIER", null), 301L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(invoiceRecordRepository, never()).findById(any());
    }

    @Test
    void issueInvoiceForOperatorIgnoresRequestOperatorIdForAuthorizationAndKeepsRule() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(invoiceRecordRepository.findFirstByChargeBillIdAndStatus(99L, InvoiceStatus.ISSUED))
                .thenReturn(Optional.empty());
        when(invoiceRecordRepository.save(any(InvoiceRecord.class))).thenAnswer(invocation -> {
            InvoiceRecord invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 301L);
            return invoice;
        });

        var response = service.issueInvoiceForOperator(billingOperator("CASHIER", 1001L), 99L,
                new IssueInvoiceRequest("client"));

        assertThat(response.id()).isEqualTo(301L);
        verify(invoiceRecordRepository).save(any(InvoiceRecord.class));
    }

    @Test
    void issueInvoiceForOperatorRejectsUnpaidBillWithStateConflict() {
        ChargeBill bill = unpaidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));

        assertThatThrownBy(() -> service.issueInvoiceForOperator(billingOperator("CASHIER", 1001L), 99L,
                new IssueInvoiceRequest("client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        verify(chargeBillRepository).findById(99L);
        verify(invoiceRecordRepository, never()).findFirstByChargeBillIdAndStatus(any(), any());
        verify(invoiceRecordRepository, never()).save(any(InvoiceRecord.class));
    }

    @Test
    void issueInvoiceForOperatorKeepsRefundedBillAllowed() {
        ChargeBill bill = paidBill();
        bill.setStatus(ChargeBillStatus.REFUNDED);
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(invoiceRecordRepository.findFirstByChargeBillIdAndStatus(99L, InvoiceStatus.ISSUED))
                .thenReturn(Optional.empty());
        when(invoiceRecordRepository.save(any(InvoiceRecord.class))).thenAnswer(invocation -> {
            InvoiceRecord invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 301L);
            return invoice;
        });

        var response = service.issueInvoiceForOperator(billingOperator("ADMIN", 1002L), 99L,
                new IssueInvoiceRequest("client"));

        assertThat(response.chargeBillId()).isEqualTo(99L);
        verify(invoiceRecordRepository).save(any(InvoiceRecord.class));
    }

    @Test
    void reprintInvoiceForOperatorRejectsNonIssuedInvoice() {
        InvoiceRecord invoice = invoiceWithStatus(301L, 99L, InvoiceStatus.VOIDED);
        LocalDateTime previousPrintedAt = invoice.getLastPrintedAt();
        when(invoiceRecordRepository.findById(301L)).thenReturn(Optional.of(invoice));

        assertThatThrownBy(() -> service.reprintInvoiceForOperator(billingOperator("CASHIER", 1001L), 301L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        assertThat(invoice.getPrintedCount()).isEqualTo(1);
        assertThat(invoice.getLastPrintedAt()).isEqualTo(previousPrintedAt);
    }

    @Test
    void createSettlementForOperatorAllowsCashierAndCreatesSettlement() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(settlementRecordRepository.findBySettlementDate(date)).thenReturn(Optional.empty());
        when(paymentRecordRepository.findByPaidAtBetween(any(), any()))
                .thenReturn(List.of(payment(100L, 99L, "20.00")));
        when(refundRecordRepository.findByStatusAndProcessedAtBetween(eq(RefundStatus.SUCCEEDED), any(), any()))
                .thenReturn(List.of(refund(201L, 99L, RefundStatus.SUCCEEDED, "5.00")));
        when(refundRecordRepository.findByStatusAndClosedAtBetween(eq(RefundStatus.MANUAL_CLOSED), any(), any()))
                .thenReturn(List.of(refund(203L, 99L, RefundStatus.MANUAL_CLOSED, "3.00")));
        when(invoiceRecordRepository.findByStatusAndIssuedAtBetween(eq(InvoiceStatus.ISSUED), any(), any()))
                .thenReturn(List.of(issuedInvoice(301L, 99L)));
        when(settlementRecordRepository.save(any(SettlementRecord.class))).thenAnswer(invocation -> {
            SettlementRecord settlement = invocation.getArgument(0);
            ReflectionTestUtils.setField(settlement, "id", 401L);
            ReflectionTestUtils.setField(settlement, "version", 0L);
            return settlement;
        });

        var response = service.createSettlementForOperator(billingOperator("CASHIER", 1001L),
                new CreateSettlementRequest(date));

        assertThat(response.id()).isEqualTo(401L);
        assertThat(response.totalPaidAmount()).isEqualByComparingTo("20.00");
        assertThat(response.totalRefundedAmount()).isEqualByComparingTo("5.00");
        assertThat(response.totalManualClosedRefundAmount()).isEqualByComparingTo("3.00");
        assertThat(response.totalInvoiceAmount()).isEqualByComparingTo("20.00");
        verify(settlementRecordRepository).save(argThat(settlement ->
                date.equals(settlement.getSettlementDate())
                        && settlement.getStatus() == SettlementStatus.GENERATED
                        && settlement.getPaymentCount() == 1
                        && settlement.getRefundCount() == 1
                        && settlement.getManualClosedRefundCount() == 1
                        && settlement.getInvoiceCount() == 1));
        verify(outboxEventPublisher).publish(eq("SettlementGeneratedEvent"), eq("SettlementRecord"), eq(401L),
                eq(0L), eq("billing.settlement.generated.v1"), eq("SETTLEMENT"), any());
    }

    @Test
    void createSettlementForOperatorRefreshesExistingGeneratedSettlement() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord existing = settlement(401L, date, SettlementStatus.GENERATED);
        when(settlementRecordRepository.findBySettlementDate(date)).thenReturn(Optional.of(existing));
        when(paymentRecordRepository.findByPaidAtBetween(any(), any()))
                .thenReturn(List.of(payment(100L, 99L, "20.00")));
        when(refundRecordRepository.findByStatusAndProcessedAtBetween(eq(RefundStatus.SUCCEEDED), any(), any()))
                .thenReturn(List.of(refund(201L, 99L, RefundStatus.SUCCEEDED, "5.00")));
        when(refundRecordRepository.findByStatusAndClosedAtBetween(eq(RefundStatus.MANUAL_CLOSED), any(), any()))
                .thenReturn(List.of());
        when(invoiceRecordRepository.findByStatusAndIssuedAtBetween(eq(InvoiceStatus.ISSUED), any(), any()))
                .thenReturn(List.of(issuedInvoice(301L, 99L)));

        var response = service.createSettlementForOperator(billingOperator("ADMIN", 1002L),
                new CreateSettlementRequest(date));

        assertThat(response.id()).isEqualTo(401L);
        assertThat(response.totalPaidAmount()).isEqualByComparingTo("20.00");
        assertThat(response.totalRefundedAmount()).isEqualByComparingTo("5.00");
        assertThat(response.refundCount()).isEqualTo(1);
        verify(settlementRecordRepository, never()).save(any(SettlementRecord.class));
        verify(outboxEventPublisher).publish(eq("SettlementRefreshedEvent"), eq("SettlementRecord"), eq(401L),
                any(), eq("billing.settlement.refreshed.v1"), eq("SETTLEMENT"), any());
    }

    @Test
    void createSettlementForOperatorReturnsConfirmedSettlementWithoutRefresh() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord existing = settlement(401L, date, SettlementStatus.CONFIRMED);
        when(settlementRecordRepository.findBySettlementDate(date)).thenReturn(Optional.of(existing));

        var response = service.createSettlementForOperator(billingOperator("ADMIN", 1002L),
                new CreateSettlementRequest(date));

        assertThat(response.id()).isEqualTo(401L);
        assertThat(response.status()).isEqualTo(SettlementStatus.CONFIRMED);
        verify(settlementRecordRepository, never()).save(any(SettlementRecord.class));
        verifyNoInteractions(paymentRecordRepository, refundRecordRepository, invoiceRecordRepository,
                outboxEventPublisher);
    }

    @Test
    void getSettlementForOperatorAllowsBillingOperatorAndReturnsSettlement() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.GENERATED);
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        var response = service.getSettlementForOperator(billingOperator("CASHIER", 1001L), 401L);

        assertThat(response.id()).isEqualTo(401L);
        assertThat(response.settlementDate()).isEqualTo(date);
        verify(settlementRecordRepository).findById(401L);
    }

    @Test
    void listSettlementsForOperatorSearchesByDateRangeAndStatus() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.CONFIRMED);
        when(settlementRecordRepository.search(date, date, SettlementStatus.CONFIRMED))
                .thenReturn(List.of(settlement));

        var response = service.listSettlementsForOperator(billingOperator("CASHIER", 1001L),
                date, date, SettlementStatus.CONFIRMED);

        assertThat(response).hasSize(1);
        assertThat(response.get(0).id()).isEqualTo(401L);
        assertThat(response.get(0).status()).isEqualTo(SettlementStatus.CONFIRMED);
        verify(settlementRecordRepository).search(date, date, SettlementStatus.CONFIRMED);
    }

    @Test
    void listSettlementsForOperatorRejectsUnauthorizedAndInvalidDateRangeBeforeRepositoryLookup() {
        LocalDate dateFrom = LocalDate.of(2026, 6, 18);
        LocalDate dateTo = LocalDate.of(2026, 6, 17);

        assertThatThrownBy(() -> service.listSettlementsForOperator(userWithRole("PATIENT", 1001L),
                dateTo, dateTo, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.listSettlementsForOperator(billingOperator("CASHIER", 1001L),
                dateFrom, dateTo, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(settlementRecordRepository, never()).search(any(), any(), any());
    }

    @Test
    void confirmSettlementForOperatorUsesCurrentAccountIdAndIgnoresRequestOperatorId() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.GENERATED);
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        var response = service.confirmSettlementForOperator(billingOperator("CASHIER", 1001L), 401L,
                new ConfirmSettlementRequest("client"));

        assertThat(response.status()).isEqualTo(SettlementStatus.CONFIRMED);
        assertThat(response.confirmedBy()).isEqualTo("1001");
        assertThat(settlement.getConfirmedBy()).isEqualTo("1001");
        assertThat(settlement.getConfirmedAt()).isNotNull();
        verify(outboxEventPublisher).publish(eq("SettlementLockedEvent"), eq("SettlementRecord"), eq(401L),
                eq(0L), eq("billing.settlement.locked.v1"), eq("SETTLEMENT"), any());
    }

    @Test
    void confirmSettlementAdjustmentForOperatorUsesCurrentAccountIdAndPublishesEvent() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.GENERATED);
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        var response = service.confirmSettlementAdjustmentForOperator(billingOperator("ADMIN", 1002L), 401L,
                new ConfirmSettlementAdjustmentRequest(new BigDecimal("1.25"), "cash diff", "client"));

        assertThat(response.adjustmentAmount()).isEqualByComparingTo("1.25");
        assertThat(response.adjustmentConfirmedBy()).isEqualTo("1002");
        assertThat(response.adjustmentReason()).isEqualTo("cash diff");
        assertThat(settlement.getAdjustmentConfirmedAt()).isNotNull();
        verify(outboxEventPublisher).publish(eq("SettlementAdjustmentConfirmedEvent"), eq("SettlementRecord"),
                eq(401L), eq(0L), eq("billing.settlement.adjustment-confirmed.v1"), eq("SETTLEMENT"), any());
    }

    @Test
    void exportSettlementForOperatorRequiresConfirmedSettlementAndPublishesEvent() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.CONFIRMED);
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        var response = service.exportSettlementForOperator(billingOperator("CASHIER", 1001L), 401L,
                new ExportSettlementRequest("XLSX", "client"));

        assertThat(response.exportedBy()).isEqualTo("1001");
        assertThat(response.exportFormat()).isEqualTo("XLSX");
        assertThat(response.exportCount()).isEqualTo(1);
        assertThat(settlement.getExportedAt()).isNotNull();
        verify(outboxEventPublisher).publish(eq("SettlementExportedEvent"), eq("SettlementRecord"),
                eq(401L), eq(0L), eq("billing.settlement.exported.v1"), eq("SETTLEMENT"), any());
    }

    @Test
    void settlementAdjustmentAndExportRejectUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.confirmSettlementAdjustmentForOperator(userWithRole("PATIENT", 1001L),
                401L, new ConfirmSettlementAdjustmentRequest(new BigDecimal("1.25"), "cash diff", "client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.exportSettlementForOperator(billingOperator("ADMIN", null), 401L,
                new ExportSettlementRequest("CSV", "client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(settlementRecordRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void exportSettlementForOperatorRejectsGeneratedSettlement() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.GENERATED);
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        assertThatThrownBy(() -> service.exportSettlementForOperator(billingOperator("ADMIN", 1002L), 401L,
                new ExportSettlementRequest("CSV", "client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        assertThat(settlement.getExportCount()).isZero();
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void createSettlementForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        CreateSettlementRequest request = new CreateSettlementRequest(date);

        assertThatThrownBy(() -> service.createSettlementForOperator(null, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.createSettlementForOperator(userWithRole("PATIENT", 1001L), request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.createSettlementForOperator(billingOperator("CASHIER", null), request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(settlementRecordRepository, paymentRecordRepository, refundRecordRepository,
                outboxEventPublisher);
    }

    @Test
    void getSettlementForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        assertThatThrownBy(() -> service.getSettlementForOperator(null, 401L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.getSettlementForOperator(userWithRole("DOCTOR", 1001L), 401L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.getSettlementForOperator(billingOperator("ADMIN", null), 401L))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(settlementRecordRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void confirmSettlementForOperatorRejectsUnauthorizedBeforeRepositoryLookup() {
        ConfirmSettlementRequest request = new ConfirmSettlementRequest("client");

        assertThatThrownBy(() -> service.confirmSettlementForOperator(null, 401L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.confirmSettlementForOperator(userWithRole("PATIENT", 1001L), 401L,
                request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.confirmSettlementForOperator(billingOperator("CASHIER", null), 401L,
                request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(settlementRecordRepository, never()).findById(any());
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void confirmSettlementForOperatorKeepsExistingStateConflictRules() {
        LocalDate date = LocalDate.of(2026, 6, 17);
        SettlementRecord settlement = settlement(401L, date, SettlementStatus.CONFIRMED);
        settlement.setConfirmedBy("old");
        when(settlementRecordRepository.findById(401L)).thenReturn(Optional.of(settlement));

        assertThatThrownBy(() -> service.confirmSettlementForOperator(billingOperator("ADMIN", 1002L), 401L,
                new ConfirmSettlementRequest("client")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));

        assertThat(settlement.getConfirmedBy()).isEqualTo("old");
        verifyNoInteractions(outboxEventPublisher);
    }

    @Test
    void invoiceAndSettlementFlow() {
        ChargeBill bill = paidBill();
        ReflectionTestUtils.setField(bill, "id", 99L);
        when(chargeBillRepository.findById(99L)).thenReturn(Optional.of(bill));
        when(invoiceRecordRepository.findFirstByChargeBillIdAndStatus(eq(99L), any())).thenReturn(Optional.empty());
        when(invoiceRecordRepository.save(any(InvoiceRecord.class))).thenAnswer(invocation -> {
            InvoiceRecord invoice = invocation.getArgument(0);
            ReflectionTestUtils.setField(invoice, "id", 301L);
            return invoice;
        });

        var invoice = service.issueInvoice(99L, new IssueInvoiceRequest("cashier"));
        assertThat(invoice.chargeBillId()).isEqualTo(99L);
        assertThat(invoice.printedCount()).isEqualTo(1);

        LocalDate date = LocalDate.of(2026, 6, 17);
        when(settlementRecordRepository.findBySettlementDate(date)).thenReturn(Optional.empty());
        when(paymentRecordRepository.findByPaidAtBetween(any(), any()))
                .thenReturn(List.of(payment(100L, 99L, "20.00")));
        when(refundRecordRepository.findByStatusAndProcessedAtBetween(eq(RefundStatus.SUCCEEDED), any(), any()))
                .thenReturn(List.of(refund(201L, 99L, RefundStatus.SUCCEEDED, "5.00")));
        when(refundRecordRepository.findByStatusAndClosedAtBetween(eq(RefundStatus.MANUAL_CLOSED), any(), any()))
                .thenReturn(List.of());
        when(invoiceRecordRepository.findByStatusAndIssuedAtBetween(eq(InvoiceStatus.ISSUED), any(), any()))
                .thenReturn(List.of(issuedInvoice(301L, 99L)));
        when(settlementRecordRepository.save(any(SettlementRecord.class))).thenAnswer(invocation -> {
            SettlementRecord settlement = invocation.getArgument(0);
            ReflectionTestUtils.setField(settlement, "id", 401L);
            ReflectionTestUtils.setField(settlement, "version", 0L);
            return settlement;
        });

        var settlement = service.createSettlement(new CreateSettlementRequest(date));
        assertThat(settlement.totalPaidAmount()).isEqualByComparingTo("20.00");
        assertThat(settlement.totalRefundedAmount()).isEqualByComparingTo("5.00");
        assertThat(settlement.invoiceCount()).isEqualTo(1);
        assertThat(settlement.totalInvoiceAmount()).isEqualByComparingTo("20.00");
        verify(outboxEventPublisher).publish(eq("SettlementGeneratedEvent"), eq("SettlementRecord"), eq(401L),
                eq(0L), eq("billing.settlement.generated.v1"), eq("SETTLEMENT"), any());
    }

    private CreateChargeBillRequest request() {
        return new CreateChargeBillRequest("REGISTRATION", 10L, 7L, BigDecimal.valueOf(20), "挂号费",
                null, null, null, null, null, null, null, null, "registration:10");
    }

    private ChargeBill unpaidBill() {
        ChargeBill bill = new ChargeBill();
        bill.setBillNo("BILLTEST");
        bill.setBusinessType(BillingBusinessType.REGISTRATION);
        bill.setBusinessId(10L);
        bill.setPatientId(7L);
        bill.setTotalAmount(BigDecimal.valueOf(20));
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setRefundedAmount(BigDecimal.ZERO);
        bill.setStatus(ChargeBillStatus.UNPAID);
        return bill;
    }

    private ChargeBill paidBill() {
        ChargeBill bill = unpaidBill();
        bill.setStatus(ChargeBillStatus.PAID);
        bill.setPaidAmount(new BigDecimal("20.00"));
        bill.setPaidAt(LocalDateTime.now());
        return bill;
    }

    private PaymentRecord payment(Long id, Long chargeBillId, String amount) {
        PaymentRecord payment = new PaymentRecord();
        ReflectionTestUtils.setField(payment, "id", id);
        payment.setPaymentNo("PAY" + id);
        payment.setChargeBillId(chargeBillId);
        payment.setAmount(new BigDecimal(amount));
        payment.setPaymentMethod("MOCK_PAY");
        payment.setPaidAt(LocalDateTime.now());
        return payment;
    }

    private RefundRecord refund(Long id, Long chargeBillId, RefundStatus status, String amount) {
        RefundRecord refund = new RefundRecord();
        ReflectionTestUtils.setField(refund, "id", id);
        ReflectionTestUtils.setField(refund, "version", 0L);
        refund.setRefundNo("RF" + id);
        refund.setChargeBillId(chargeBillId);
        refund.setPaymentRecordId(100L);
        refund.setBusinessType(BillingBusinessType.REGISTRATION);
        refund.setBusinessId(10L);
        refund.setPatientId(7L);
        refund.setAmount(new BigDecimal(amount));
        refund.setStatus(status);
        refund.setReason("退费");
        refund.setAppliedAt(LocalDateTime.now());
        return refund;
    }

    private InvoiceRecord issuedInvoice(Long id, Long chargeBillId) {
        return invoiceWithStatus(id, chargeBillId, InvoiceStatus.ISSUED);
    }

    private InvoiceRecord invoiceWithStatus(Long id, Long chargeBillId, InvoiceStatus status) {
        InvoiceRecord invoice = new InvoiceRecord();
        ReflectionTestUtils.setField(invoice, "id", id);
        ReflectionTestUtils.setField(invoice, "version", 0L);
        invoice.setInvoiceNo("INV" + id);
        invoice.setChargeBillId(chargeBillId);
        invoice.setInvoiceAmount(new BigDecimal("20.00"));
        invoice.setStatus(status);
        invoice.setIssuedAt(LocalDateTime.now().minusMinutes(5));
        invoice.setPrintedCount(1);
        invoice.setLastPrintedAt(invoice.getIssuedAt());
        return invoice;
    }

    private SettlementRecord settlement(Long id, LocalDate date, SettlementStatus status) {
        SettlementRecord settlement = new SettlementRecord();
        ReflectionTestUtils.setField(settlement, "id", id);
        ReflectionTestUtils.setField(settlement, "version", 0L);
        settlement.setSettlementDate(date);
        settlement.setTotalPaidAmount(new BigDecimal("20.00"));
        settlement.setTotalRefundedAmount(new BigDecimal("5.00"));
        settlement.setPaymentCount(1);
        settlement.setRefundCount(1);
        settlement.setInvoiceCount(0);
        settlement.setStatus(status);
        return settlement;
    }

    private CurrentUserInfo patientUser(Long patientId) {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), patientId, null, null, null,
                "default", 0L, 0L);
    }

    private CurrentUserInfo staffUserWithPatientId(String role, Long patientId) {
        return new CurrentUserInfo(2L, role, Set.of(role), patientId, 10L, null, null,
                "default", 0L, 0L);
    }

    private CurrentUserInfo billingOperator(String role, Long accountId) {
        return new CurrentUserInfo(accountId, role, Set.of(role), null, 10L, null, null,
                "default", 0L, 0L);
    }

    private CurrentUserInfo userWithRole(String role, Long accountId) {
        return new CurrentUserInfo(accountId, role, Set.of(role), null, 10L, null, null,
                "default", 0L, 0L);
    }
}

package com.neusoft.cloudclinic.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.RefundRecord;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
import com.neusoft.cloudclinic.billing.dto.ApplyRefundRequest;
import com.neusoft.cloudclinic.billing.dto.RefundResponse;
import com.neusoft.cloudclinic.billing.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.billing.repository.ChargeBillRepository;
import com.neusoft.cloudclinic.billing.repository.ChargeItemRepository;
import com.neusoft.cloudclinic.billing.repository.InvoiceRecordRepository;
import com.neusoft.cloudclinic.billing.repository.PaymentRecordRepository;
import com.neusoft.cloudclinic.billing.repository.RefundRecordRepository;
import com.neusoft.cloudclinic.billing.repository.SettlementRecordRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class BillingApplicationServiceRefundIntegrityTest {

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
    private final AtomicLong generatedIds = new AtomicLong(7000L);

    private BillingApplicationService service;

    @BeforeEach
    void setUp() {
        service = new BillingApplicationService(chargeBillRepository, chargeItemRepository,
                paymentRecordRepository, refundRecordRepository, invoiceRecordRepository,
                settlementRecordRepository, outboxEventPublisher, outboxDispatcher, idempotencyService,
                archiveReadinessClient);
        when(refundRecordRepository.save(any(RefundRecord.class))).thenAnswer(invocation -> {
            RefundRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                ReflectionTestUtils.setField(record, "id", generatedIds.incrementAndGet());
            }
            return record;
        });
        when(refundRecordRepository.findFirstByChargeBillIdAndStatusIn(anyLong(), anyList()))
                .thenReturn(Optional.empty());
        when(paymentRecordRepository.findFirstByChargeBillIdOrderByPaidAtDesc(anyLong()))
                .thenReturn(Optional.empty());
        doAnswer(invocation -> ((Supplier<?>) invocation.getArgument(5)).get())
                .when(idempotencyService)
                .execute(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void cashierRefundRejectsForgedBusinessType() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "窗口退费",
                "forged-cashier", "EXAMINATION", 42L);

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(cashier(), 7L, request, "idem-cashier-1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void cashierRefundRejectsForgedBusinessId() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "窗口退费",
                "forged-cashier", "REGISTRATION", 999L);

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(cashier(), 7L, request, "idem-cashier-2"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void cashierRefundDerivesBusinessFieldsAndOperatorFromChargeBillAndCurrentUser() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "窗口退费",
                "forged-cashier", null, null);

        RefundResponse response = service.applyRefundForCurrentPatient(cashier(), 7L, request, "idem-cashier-3");

        ArgumentCaptor<RefundRecord> captor = ArgumentCaptor.forClass(RefundRecord.class);
        verify(refundRecordRepository).save(captor.capture());
        RefundRecord saved = captor.getValue();
        assertThat(saved.getBusinessType()).isEqualTo(BillingBusinessType.REGISTRATION);
        assertThat(saved.getBusinessId()).isEqualTo(42L);
        assertThat(saved.getOperatorId()).isEqualTo("9001");
        assertThat(saved.getStatus()).isEqualTo(RefundStatus.APPLIED);
        assertThat(response.businessType()).isEqualTo(BillingBusinessType.REGISTRATION);
        assertThat(response.businessId()).isEqualTo(42L);
    }

    @Test
    void internalRefundRejectsCrossBusinessForgeryFromNonPharmacyCaller() {
        ChargeBill bill = bill(7L, BillingBusinessType.PRESCRIPTION, 55L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "伪造退药",
                "forged-operator", "PHARMACY_RETURN", 77L);

        assertThatThrownBy(() -> service.applyRefund(7L, request, "idem-internal-1", "registration-service"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void internalRefundRejectsPharmacyReturnWithoutBusinessId() {
        ChargeBill bill = bill(7L, BillingBusinessType.PRESCRIPTION, 55L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "退药缺少记录",
                "pharmacy-staff-123", "PHARMACY_RETURN", null);

        assertThatThrownBy(() -> service.applyRefund(7L, request, "idem-internal-2", "pharmacy-service"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void internalRefundRejectsPharmacyReturnForNonPrescriptionBill() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "跨业务退药",
                "pharmacy-staff-123", "PHARMACY_RETURN", 77L);

        assertThatThrownBy(() -> service.applyRefund(7L, request, "idem-internal-3", "pharmacy-service"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void internalRefundRejectsForgedBusinessIdWhenTypeMatches() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "伪造业务单号",
                "registration-service", "REGISTRATION", 999L);

        assertThatThrownBy(() -> service.applyRefund(7L, request, "idem-internal-4", "registration-service"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void pharmacyServiceRefundAllowsPrescriptionReturnAndDerivesOperatorFromToken() {
        ChargeBill bill = bill(7L, BillingBusinessType.PRESCRIPTION, 55L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "药房退药",
                "pharmacy-staff-123", "PHARMACY_RETURN", 77L);

        RefundResponse response = service.applyRefund(7L, request, "idem-pharmacy-1", "pharmacy-service");

        ArgumentCaptor<RefundRecord> captor = ArgumentCaptor.forClass(RefundRecord.class);
        verify(refundRecordRepository).save(captor.capture());
        RefundRecord saved = captor.getValue();
        assertThat(saved.getBusinessType()).isEqualTo(BillingBusinessType.PHARMACY_RETURN);
        assertThat(saved.getBusinessId()).isEqualTo(77L);
        assertThat(saved.getOperatorId()).isEqualTo("pharmacy-service");
        assertThat(saved.getOperatorId()).isNotEqualTo("pharmacy-staff-123");
        assertThat(response.businessType()).isEqualTo(BillingBusinessType.PHARMACY_RETURN);
        assertThat(response.businessId()).isEqualTo(77L);
        assertThat(response.id()).isNotNull();
        assertThat(response.refundNo()).startsWith("RF");
        System.out.println("[refund-integrity] id=" + response.id() + " refundNo=" + response.refundNo()
                + " businessType=" + response.businessType() + " businessId=" + response.businessId()
                + " operatorId=" + saved.getOperatorId());
    }

    @Test
    void internalRefundDerivesOperatorFromServiceTokenForMatchingBusiness() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "挂号退费",
                "forged-operator", "REGISTRATION", 42L);

        RefundResponse response = service.applyRefund(7L, request, "idem-internal-5", "registration-service");

        ArgumentCaptor<RefundRecord> captor = ArgumentCaptor.forClass(RefundRecord.class);
        verify(refundRecordRepository).save(captor.capture());
        RefundRecord saved = captor.getValue();
        assertThat(saved.getBusinessType()).isEqualTo(BillingBusinessType.REGISTRATION);
        assertThat(saved.getBusinessId()).isEqualTo(42L);
        assertThat(saved.getOperatorId()).isEqualTo("registration-service");
        assertThat(response.businessType()).isEqualTo(BillingBusinessType.REGISTRATION);
        assertThat(response.businessId()).isEqualTo(42L);
    }

    @Test
    void cashierCannotUsePharmacyReturnOverride() {
        ChargeBill bill = bill(7L, BillingBusinessType.PRESCRIPTION, 55L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "收费员伪造退药",
                "forged-cashier", "PHARMACY_RETURN", 77L);

        assertThatThrownBy(() -> service.applyRefundForCurrentPatient(cashier(), 7L, request, "idem-cashier-4"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    @Test
    void internalRefundRequiresCallerServiceToken() {
        ChargeBill bill = bill(7L, BillingBusinessType.REGISTRATION, 42L);
        when(chargeBillRepository.findById(7L)).thenReturn(Optional.of(bill));
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("100.00"), "无令牌",
                "forged-operator", null, null);

        assertThatThrownBy(() -> service.applyRefund(7L, request, "idem-internal-6", " "))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.SERVICE_AUTH_REQUIRED));

        verify(refundRecordRepository, never()).save(any(RefundRecord.class));
    }

    private CurrentUserInfo cashier() {
        return new CurrentUserInfo(9001L, "CASHIER", Set.of("CASHIER"), null, null, null, null,
                "default", 1L, 1L);
    }

    private ChargeBill bill(Long id, BillingBusinessType businessType, Long businessId) {
        ChargeBill bill = new ChargeBill();
        ReflectionTestUtils.setField(bill, "id", id);
        ReflectionTestUtils.setField(bill, "version", 0L);
        bill.setBillNo("BILLTEST" + id);
        bill.setBusinessType(businessType);
        bill.setBusinessId(businessId);
        bill.setPatientId(7L);
        bill.setTotalAmount(new BigDecimal("100.00"));
        bill.setPaidAmount(new BigDecimal("100.00"));
        bill.setRefundedAmount(BigDecimal.ZERO);
        bill.setStatus(ChargeBillStatus.PAID);
        return bill;
    }
}

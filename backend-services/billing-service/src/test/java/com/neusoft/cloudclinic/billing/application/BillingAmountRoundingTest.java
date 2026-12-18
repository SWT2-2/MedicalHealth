package com.neusoft.cloudclinic.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeItem;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.billing.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.billing.repository.ChargeBillRepository;
import com.neusoft.cloudclinic.billing.repository.ChargeItemRepository;
import com.neusoft.cloudclinic.billing.repository.InvoiceRecordRepository;
import com.neusoft.cloudclinic.billing.repository.PaymentRecordRepository;
import com.neusoft.cloudclinic.billing.repository.RefundRecordRepository;
import com.neusoft.cloudclinic.billing.repository.SettlementRecordRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * P2-13: charge bill / charge item money must be normalised to DECIMAL(12,2) with HALF_UP.
 */
class BillingAmountRoundingTest {

    private final ChargeBillRepository chargeBillRepository = mock(ChargeBillRepository.class);
    private final ChargeItemRepository chargeItemRepository = mock(ChargeItemRepository.class);

    private final BillingApplicationService service = new BillingApplicationService(
            chargeBillRepository,
            chargeItemRepository,
            mock(PaymentRecordRepository.class),
            mock(RefundRecordRepository.class),
            mock(InvoiceRecordRepository.class),
            mock(SettlementRecordRepository.class),
            mock(BillingOutboxEventPublisher.class),
            mock(BillingOutboxDispatcher.class),
            mock(IdempotencyService.class),
            mock(MedicalRecordArchiveReadinessClient.class));

    @Test
    void createChargeBillNormalizesSubCentAmountToTwoDecimals() {
        when(chargeBillRepository.findByBusinessTypeAndBusinessId(BillingBusinessType.EXAMINATION, 42L))
                .thenReturn(Optional.empty());
        when(chargeBillRepository.save(any(ChargeBill.class))).thenAnswer(invocation -> {
            ChargeBill bill = invocation.getArgument(0);
            ReflectionTestUtils.setField(bill, "id", 9001L);
            return bill;
        });
        when(chargeItemRepository.save(any(ChargeItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateChargeBillResult result = service.createChargeBill(new CreateChargeBillRequest(
                "EXAMINATION", 42L, 7L, new BigDecimal("10.005"), "胸部CT平扫",
                null, null, null, null, null, null, null, null, null), "medical-tech-service");

        ArgumentCaptor<ChargeBill> savedBill = ArgumentCaptor.forClass(ChargeBill.class);
        verify(chargeBillRepository).save(savedBill.capture());
        ArgumentCaptor<ChargeItem> savedItem = ArgumentCaptor.forClass(ChargeItem.class);
        verify(chargeItemRepository).save(savedItem.capture());

        assertThat(result.created()).isTrue();
        assertThat(result.chargeBillId()).isEqualTo(9001L);
        assertThat(savedBill.getValue().getTotalAmount()).isEqualByComparingTo(new BigDecimal("10.01"));
        assertThat(savedBill.getValue().getTotalAmount().scale()).isEqualTo(2);
        assertThat(savedItem.getValue().getUnitPrice()).isEqualByComparingTo(new BigDecimal("10.01"));
        assertThat(savedItem.getValue().getAmount()).isEqualByComparingTo(new BigDecimal("10.01"));
    }
}

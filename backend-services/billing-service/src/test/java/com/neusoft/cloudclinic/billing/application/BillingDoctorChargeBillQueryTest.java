package com.neusoft.cloudclinic.billing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.dto.ChargeBillResponse;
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
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * DEF-009: DOCTOR may read charge bills through the list endpoint, but only bills linked to the
 * doctor's own staff id. Settlement endpoints keep the CASHIER/ADMIN restriction.
 */
class BillingDoctorChargeBillQueryTest {

    private final ChargeBillRepository chargeBillRepository = mock(ChargeBillRepository.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final BillingApplicationService service = new BillingApplicationService(
            chargeBillRepository,
            mock(ChargeItemRepository.class),
            mock(PaymentRecordRepository.class),
            mock(RefundRecordRepository.class),
            mock(InvoiceRecordRepository.class),
            mock(SettlementRecordRepository.class),
            mock(BillingOutboxEventPublisher.class),
            mock(BillingOutboxDispatcher.class),
            mock(IdempotencyService.class),
            archiveReadinessClient);

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void doctorQueryRestrictsToOwnStaffIdAndAppliesPatientAndVisitCaseFilters() throws Exception {
        ChargeBill bill = bill(12L, 7L, 5001L, 77L);
        when(chargeBillRepository.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(bill));

        List<ChargeBillResponse> responses = service.listChargeBills(doctor(77L), 7L, 5001L,
                null, null, null, null);

        assertThat(responses).singleElement().satisfies(response -> {
            assertThat(response.id()).isEqualTo(12L);
            assertThat(response.doctorStaffId()).isEqualTo(77L);
            assertThat(response.visitCaseId()).isEqualTo(5001L);
        });
        ArgumentCaptor<Specification<ChargeBill>> specCaptor = ArgumentCaptor.forClass(Specification.class);
        verify(chargeBillRepository).findAll(specCaptor.capture(), any(Sort.class));

        Root<ChargeBill> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Path doctorPath = mock(Path.class);
        Path patientPath = mock(Path.class);
        Path visitCasePath = mock(Path.class);
        when(root.get("doctorStaffId")).thenReturn(doctorPath);
        when(root.get("patientId")).thenReturn(patientPath);
        when(root.get("visitCaseId")).thenReturn(visitCasePath);

        specCaptor.getValue().toPredicate(root, query, cb);

        verify(cb).equal(doctorPath, 77L);
        verify(cb).equal(patientPath, 7L);
        verify(cb).equal(visitCasePath, 5001L);
    }

    @Test
    void doctorWithoutStaffIdIsForbidden() {
        assertThatThrownBy(() -> service.listChargeBills(doctor(null), null, null, null, null, null, null))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
                    assertThat(ex.getDetailMessage()).contains("staff id");
                });
        verifyNoInteractions(chargeBillRepository);
    }

    @Test
    void doctorCannotQuerySettlements() {
        assertThatThrownBy(() -> service.listSettlementsForOperator(doctor(77L), null, null, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    private CurrentUserInfo doctor(Long staffId) {
        return new CurrentUserInfo(3001L, "DOCTOR", Set.of("DOCTOR"), null, staffId, 2L, 30L,
                "default", 1L, 1L);
    }

    private ChargeBill bill(Long id, Long patientId, Long visitCaseId, Long doctorStaffId) {
        ChargeBill bill = new ChargeBill();
        ReflectionTestUtils.setField(bill, "id", id);
        ReflectionTestUtils.setField(bill, "version", 0L);
        bill.setBillNo("BILL" + id);
        bill.setBusinessType(BillingBusinessType.EXAMINATION);
        bill.setBusinessId(42L);
        bill.setPatientId(patientId);
        bill.setTotalAmount(new BigDecimal("100.00"));
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setRefundedAmount(BigDecimal.ZERO);
        bill.setStatus(ChargeBillStatus.UNPAID);
        bill.setVisitCaseId(visitCaseId);
        bill.setDoctorStaffId(doctorStaffId);
        return bill;
    }
}

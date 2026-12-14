package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewRecord;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateChargeBillResult;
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
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PrescriptionApplicationServiceTest {

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository =
            mock(PrescriptionAiReviewRecordRepository.class);
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository =
            mock(PrescriptionPaymentReadModelRepository.class);
    private final PrescriptionOutboxEventPublisher outboxEventPublisher = mock(PrescriptionOutboxEventPublisher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final PrescriptionApplicationService service = new PrescriptionApplicationService(
            prescriptionRepository,
            itemRepository,
            aiReviewRecordRepository,
            paymentReadModelRepository,
            mock(InboxEventRepository.class),
            outboxEventPublisher,
            mock(PrescriptionOutboxDispatcher.class),
            billingServiceClient,
            mock(OutpatientServiceClient.class),
            mock(PharmacyServiceClient.class),
            mock(CatalogServiceClient.class),
            mock(AiSceneClient.class),
            mock(IdempotencyService.class),
            new ObjectMapper().findAndRegisterModules());

    @Test
    void confirmRejectsWhenBillingCannotCreateChargeBill() {
        Prescription prescription = prescription();
        PrescriptionAiReviewRecord review = reviewRecord(prescription);
        when(prescriptionRepository.findById(10L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(20L)).thenReturn(Optional.of(review));
        when(paymentReadModelRepository.findByPrescriptionId(10L)).thenReturn(Optional.empty());
        when(billingServiceClient.createPrescriptionBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(null, "BILL_PENDING", false));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(10L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.confirm(doctorUser(), 10L,
                new ConfirmPrescriptionRequest(20L, null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("处方账单创建失败");

        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.DRAFT);
        assertThat(prescription.getConfirmedAiReviewId()).isNull();
        assertThat(prescription.getChargeBillId()).isNull();
        assertThat(review.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    private Prescription prescription() {
        Prescription prescription = new Prescription();
        ReflectionTestUtils.setField(prescription, "id", 10L);
        ReflectionTestUtils.setField(prescription, "version", 0L);
        prescription.setPrescriptionNo("RXTEST");
        prescription.setStatus(PrescriptionStatus.DRAFT);
        prescription.setVisitCaseId(30L);
        prescription.setRegistrationId(40L);
        prescription.setPatientId(7L);
        prescription.setDoctorStaffId(41L);
        prescription.setDepartmentId(11L);
        prescription.setTotalAmount(BigDecimal.valueOf(25));
        return prescription;
    }

    private PrescriptionAiReviewRecord reviewRecord(Prescription prescription) {
        PrescriptionAiReviewRecord record = new PrescriptionAiReviewRecord();
        ReflectionTestUtils.setField(record, "id", 20L);
        record.setPrescriptionId(prescription.getId());
        record.setPrescriptionVersion(prescription.getVersion());
        record.setReviewStatus(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setRiskLevel("LOW");
        record.setReviewedAt(LocalDateTime.now());
        return record;
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null,
                41L, 11L, 31L, "default", 1L, 1L);
    }
}

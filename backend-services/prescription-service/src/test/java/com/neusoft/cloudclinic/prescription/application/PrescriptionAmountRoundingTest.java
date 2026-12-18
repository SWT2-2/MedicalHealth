package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.dto.CreatePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionItemRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.dto.VisitCaseSnapshot;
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
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * P2-13: every prescription line is rounded to the persisted DECIMAL(12,2) scale before the total
 * is accumulated, so the order total equals the sum of the stored line amounts (no drift).
 */
class PrescriptionAmountRoundingTest {

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);

    private final PrescriptionApplicationService service = new PrescriptionApplicationService(
            prescriptionRepository,
            itemRepository,
            mock(PrescriptionAiReviewRecordRepository.class),
            mock(PrescriptionPaymentReadModelRepository.class),
            mock(InboxEventRepository.class),
            mock(PrescriptionOutboxEventPublisher.class),
            mock(PrescriptionOutboxDispatcher.class),
            mock(BillingServiceClient.class),
            outpatientServiceClient,
            mock(PharmacyServiceClient.class),
            catalogServiceClient,
            mock(AiSceneClient.class),
            mock(IdempotencyService.class),
            new ObjectMapper().findAndRegisterModules());

    @Test
    void multiLineTotalIsSumOfRoundedLineAmountsWithoutDrift() {
        when(outpatientServiceClient.getVisitCase(30L)).thenReturn(visitCase());
        when(catalogServiceClient.resolveMedicine(any(), anyString(), anyString()))
                .thenReturn(medicine(1L, "1.005"), medicine(2L, "1.005"));
        when(prescriptionRepository.save(any(Prescription.class))).thenAnswer(invocation -> {
            Prescription saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        PrescriptionResponse response = service.createDraft(doctorUser(), new CreatePrescriptionDraftRequest(
                null, 30L, 40L, 7L, 11L, "上呼吸道感染", null,
                List.of(item(1L, "药品甲"), item(2L, "药品乙"))));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PrescriptionItem>> savedItems = ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(itemRepository).saveAll(savedItems.capture());

        // 1.005 * 1 rounds HALF_UP to 1.01 per line; the unrounded sum would be 2.010.
        assertThat(savedItems.getValue()).extracting(PrescriptionItem::getAmount)
                .containsExactly(new BigDecimal("1.01"), new BigDecimal("1.01"));
        assertThat(response.totalAmount()).isEqualByComparingTo(new BigDecimal("2.02"));
        assertThat(response.totalAmount().scale()).isEqualTo(2);
    }

    private VisitCaseSnapshot visitCase() {
        return new VisitCaseSnapshot(30L, "VISIT30", 40L, 7L, "张三", 11L, "内科", 21L, 41L, "李医生",
                null, null, "IN_CONSULTATION", 0L);
    }

    private CatalogServiceClient.MedicineSnapshot medicine(Long id, String price) {
        return new CatalogServiceClient.MedicineSnapshot(id, "药品" + id, new BigDecimal(price), "ENABLED");
    }

    private PrescriptionItemRequest item(Long drugId, String drugName) {
        return new PrescriptionItemRequest(drugId, drugName, "0.5g", "口服", "每日三次", 7, 1,
                new BigDecimal("1.005"), null);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 41L, 11L, 31L, "default", 1L, 1L);
    }
}

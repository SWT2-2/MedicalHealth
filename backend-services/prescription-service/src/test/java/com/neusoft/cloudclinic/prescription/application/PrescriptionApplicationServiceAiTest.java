package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewRecord;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.AiConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.AiPrescriptionDraftResult;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionReviewRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionAiReviewResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionItemRequest;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * T4-2 internal contract tests: the three AI steps are each independently idempotent, the model
 * supplied price is always overwritten by the catalog price, the previous ready-for-confirm review
 * is superseded, and a high-risk review without a manual override is rejected.
 */
class PrescriptionApplicationServiceAiTest {

    private static final Long VISIT_CASE_ID = 5001L;
    private static final Long PRESCRIPTION_ID = 1500L;
    private static final Long DOCTOR_STAFF_ID = 77L;

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository =
            mock(PrescriptionAiReviewRecordRepository.class);
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository =
            mock(PrescriptionPaymentReadModelRepository.class);
    private final PrescriptionOutboxEventPublisher outboxEventPublisher = mock(PrescriptionOutboxEventPublisher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final OutpatientServiceClient outpatientServiceClient = mock(OutpatientServiceClient.class);
    private final CatalogServiceClient catalogServiceClient = mock(CatalogServiceClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private final PrescriptionApplicationService service = new PrescriptionApplicationService(
            prescriptionRepository,
            itemRepository,
            aiReviewRecordRepository,
            paymentReadModelRepository,
            mock(InboxEventRepository.class),
            outboxEventPublisher,
            mock(PrescriptionOutboxDispatcher.class),
            billingServiceClient,
            outpatientServiceClient,
            mock(PharmacyServiceClient.class),
            catalogServiceClient,
            mock(AiSceneClient.class),
            idempotencyService,
            new ObjectMapper().findAndRegisterModules());

    @BeforeEach
    void setUp() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
        when(outpatientServiceClient.getVisitCase(VISIT_CASE_ID)).thenReturn(new VisitCaseSnapshot(VISIT_CASE_ID,
                "V202612180001", 900L, 100L, "张三", 2L, "内科", 30L, DOCTOR_STAFF_ID, "李医生",
                LocalDate.of(2026, 12, 18), 800L, "IN_CONSULTATION", 1L));
        when(prescriptionRepository.save(any(Prescription.class))).thenAnswer(invocation -> {
            Prescription prescription = invocation.getArgument(0);
            if (prescription.getId() == null) {
                ReflectionTestUtils.setField(prescription, "id", PRESCRIPTION_ID);
                ReflectionTestUtils.setField(prescription, "version", 0L);
            }
            return prescription;
        });
        when(itemRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(catalogServiceClient.resolveMedicine(any(), anyString(), anyString()))
                .thenReturn(new CatalogServiceClient.MedicineSnapshot(1L, "阿莫西林胶囊",
                        new BigDecimal("12.50"), "ENABLED"));
        when(aiReviewRecordRepository.save(any(PrescriptionAiReviewRecord.class)))
                .thenAnswer(invocation -> {
                    PrescriptionAiReviewRecord record = invocation.getArgument(0);
                    if (record.getId() == null) {
                        ReflectionTestUtils.setField(record, "id", 3300L);
                    }
                    return record;
                });
    }

    @Test
    void saveAiDraftOverwritesModelPriceWithCatalogPrice() {
        AiPrescriptionDraftResult result = service.saveAiDraft(doctorActor(DOCTOR_STAFF_ID),
                new AiSavePrescriptionDraftRequest(null, VISIT_CASE_ID, null, "上呼吸道感染", null,
                        List.of(new PrescriptionItemRequest(1L, "阿莫西林胶囊", "0.5g", "口服", "每日三次", 3, 2,
                                new BigDecimal("0.01"), "模型给出的错误价格"))),
                "agent:pa-1:rx:draft");

        assertThat(result.prescriptionId()).isEqualTo(PRESCRIPTION_ID);
        assertThat(result.prescriptionNo()).startsWith("RX");
        assertThat(result.status()).isEqualTo(PrescriptionStatus.DRAFT);

        ArgumentCaptor<List<PrescriptionItem>> itemsCaptor = ArgumentCaptor.forClass(List.class);
        verify(itemRepository).saveAll(itemsCaptor.capture());
        PrescriptionItem item = itemsCaptor.getValue().get(0);
        assertThat(item.getUnitPrice()).isEqualByComparingTo(new BigDecimal("12.50"));
        assertThat(item.getAmount()).isEqualByComparingTo(new BigDecimal("25.00"));
        assertThat(item.getPrescriptionId()).isEqualTo(PRESCRIPTION_ID);
        verify(catalogServiceClient).resolveMedicine(eq(1L), eq("阿莫西林胶囊"), anyString());
    }

    @Test
    void saveAiReviewSupersedesPreviousReadyForConfirmRecordAndBindsAiRecord() {
        Prescription prescription = draftPrescription(3L);
        PrescriptionAiReviewRecord previous = reviewRecord(3001L, PRESCRIPTION_ID, PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "LOW", 3L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(PRESCRIPTION_ID))
                .thenReturn(List.of(previous));

        PrescriptionAiReviewResponse response = service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(3L, "CRITICAL", "LOW", false, "AIR-7001"), "agent:pa-1:rx:review");

        assertThat(previous.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.SUPERSEDED);
        assertThat(response.prescriptionId()).isEqualTo(PRESCRIPTION_ID);
        assertThat(response.prescriptionVersion()).isEqualTo(3L);
        assertThat(response.reviewStatus()).isEqualTo(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        assertThat(response.riskLevel()).isEqualTo("CRITICAL");
        assertThat(response.rawResult()).contains("AIR-7001").contains("\"finalRisk\":\"CRITICAL\"");
    }

    @Test
    void saveAiReviewTakesTheHigherOfDeterministicAndAiRisk() {
        Prescription prescription = draftPrescription(4L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(PRESCRIPTION_ID))
                .thenReturn(List.of());
        ArgumentCaptor<PrescriptionAiReviewRecord> saved = ArgumentCaptor.forClass(PrescriptionAiReviewRecord.class);

        service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(4L, "LOW", "MEDIUM", false, "AIR-7002"), "agent:pa-2:rx:review");
        verify(aiReviewRecordRepository).save(saved.capture());
        assertThat(saved.getAllValues().get(saved.getAllValues().size() - 1).getRiskLevel()).isEqualTo("MEDIUM");

        service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(4L, "MEDIUM", "UNKNOWN", false, "AIR-7003"), "agent:pa-3:rx:review");
        verify(aiReviewRecordRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(saved.getAllValues().size() - 1).getRiskLevel()).isEqualTo("UNKNOWN");
    }

    @Test
    void saveAiReviewForcesHighRiskWhenDegraded() {
        Prescription prescription = draftPrescription(5L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(PRESCRIPTION_ID))
                .thenReturn(List.of());
        ArgumentCaptor<PrescriptionAiReviewRecord> saved = ArgumentCaptor.forClass(PrescriptionAiReviewRecord.class);

        PrescriptionAiReviewResponse response = service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(5L, "LOW", "LOW", true, "AIR-7004"), "agent:pa-4:rx:review");

        assertThat(response.riskLevel()).isEqualTo("HIGH");
        verify(aiReviewRecordRepository).save(saved.capture());
        assertThat(saved.getValue().getRawResult()).contains("\"degraded\":true");
    }

    @Test
    void saveAiReviewRejectsStalePrescriptionVersion() {
        Prescription prescription = draftPrescription(6L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(5L, "LOW", "LOW", false, "AIR-7005"), "agent:pa-5:rx:review"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI_REVIEW_REQUIRED")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    @Test
    void confirmAiRequiresManualOverrideReasonForHighRiskReview() {
        Prescription prescription = draftPrescription(7L);
        PrescriptionAiReviewRecord record = reviewRecord(3100L, PRESCRIPTION_ID, PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "HIGH", 7L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(3100L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.confirmAi(doctorActor(DOCTOR_STAFF_ID),
                new AiConfirmPrescriptionRequest(null, PRESCRIPTION_ID, 3100L, null), "agent:pa-6:rx:confirm"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI_HIGH_RISK_OVERRIDE_REQUIRED");

        verifyNoInteractions(billingServiceClient);
    }

    @Test
    void confirmAiRejectsReviewRecordOfAnotherPrescription() {
        Prescription prescription = draftPrescription(8L);
        PrescriptionAiReviewRecord foreign = reviewRecord(3200L, 9999L, PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "LOW", 8L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(3200L)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service.confirmAi(doctorActor(DOCTOR_STAFF_ID),
                new AiConfirmPrescriptionRequest(null, PRESCRIPTION_ID, 3200L, "临床判断可耐受"),
                "agent:pa-7:rx:confirm"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(billingServiceClient);
    }

    @Test
    void confirmAiSucceedsWithManualOverrideAndCreatesBill() {
        Prescription prescription = draftPrescription(9L);
        PrescriptionAiReviewRecord record = reviewRecord(3300L, PRESCRIPTION_ID, PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "HIGH", 9L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(3300L)).thenReturn(Optional.of(record));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(PRESCRIPTION_ID)).thenReturn(List.of());
        when(paymentReadModelRepository.findByPrescriptionId(PRESCRIPTION_ID)).thenReturn(Optional.empty());
        when(paymentReadModelRepository.save(any())).thenAnswer(invocation -> {
            var payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 4400L);
            return payment;
        });
        when(billingServiceClient.createPrescriptionBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(8801L, "UNPAID", true));

        var response = service.confirmAi(doctorActor(DOCTOR_STAFF_ID),
                new AiConfirmPrescriptionRequest(null, PRESCRIPTION_ID, 3300L, "已与患者沟通风险并获知情同意"),
                "agent:pa-8:rx:confirm");

        assertThat(response.status()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(response.chargeBillId()).isEqualTo(8801L);
        assertThat(response.manualOverrideReason()).isEqualTo("已与患者沟通风险并获知情同意");
        assertThat(record.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.CONFIRMED_BOUND);
    }

    @Test
    void crossDoctorActorIsRejectedForDraftReviewAndConfirm() {
        Prescription prescription = draftPrescription(10L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        InternalActorEnvelope otherDoctor = doctorActor(99L);

        assertThatThrownBy(() -> service.saveAiDraft(otherDoctor,
                new AiSavePrescriptionDraftRequest(null, VISIT_CASE_ID, null, "诊断", null,
                        List.of(new PrescriptionItemRequest(1L, "阿莫西林胶囊", "0.5g", "口服", "每日三次", 3, 1,
                                null, null))),
                "agent:pa-9:rx:draft"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        assertThatThrownBy(() -> service.saveAiReview(otherDoctor,
                reviewRequest(10L, "LOW", "LOW", false, "AIR-7009"), "agent:pa-10:rx:review"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        assertThatThrownBy(() -> service.confirmAi(otherDoctor,
                new AiConfirmPrescriptionRequest(null, PRESCRIPTION_ID, 3300L, "理由充分"),
                "agent:pa-11:rx:confirm"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(billingServiceClient);
    }

    @Test
    void patientRoleIsRejectedForAiPrescriptionEndpoints() {
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(draftPrescription(11L)));

        assertThatThrownBy(() -> service.saveAiReview(patientActor(),
                reviewRequest(11L, "LOW", "LOW", false, "AIR-7010"), "agent:pa-12:rx:review"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("患者无权访问处方助手内部接口");
    }

    @Test
    void eachAiStepUsesItsOwnIdempotencyAction() {
        Prescription prescription = draftPrescription(12L);
        PrescriptionAiReviewRecord record = reviewRecord(3400L, PRESCRIPTION_ID, PrescriptionAiReviewStatus.READY_FOR_CONFIRM, "LOW", 12L);
        when(prescriptionRepository.findById(PRESCRIPTION_ID)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(PRESCRIPTION_ID))
                .thenReturn(List.of());
        when(aiReviewRecordRepository.findById(3400L)).thenReturn(Optional.of(record));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(PRESCRIPTION_ID)).thenReturn(List.of());
        when(paymentReadModelRepository.findByPrescriptionId(PRESCRIPTION_ID)).thenReturn(Optional.empty());
        when(paymentReadModelRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(billingServiceClient.createPrescriptionBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(8802L, "UNPAID", true));

        service.saveAiDraft(doctorActor(DOCTOR_STAFF_ID),
                new AiSavePrescriptionDraftRequest(null, VISIT_CASE_ID, null, "诊断", null,
                        List.of(new PrescriptionItemRequest(1L, "阿莫西林胶囊", "0.5g", "口服", "每日三次", 3, 1,
                                null, null))),
                "agent:pa-13:rx:draft");
        service.saveAiReview(doctorActor(DOCTOR_STAFF_ID),
                reviewRequest(12L, "LOW", "LOW", false, "AIR-7011"), "agent:pa-13:rx:review");
        service.confirmAi(doctorActor(DOCTOR_STAFF_ID),
                new AiConfirmPrescriptionRequest(null, PRESCRIPTION_ID, 3400L, null), "agent:pa-13:rx:confirm");

        ArgumentCaptor<String> actions = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(idempotencyService, org.mockito.Mockito.times(3))
                .execute(keys.capture(), actions.capture(), any(), any(), any(), any());
        assertThat(actions.getAllValues()).containsExactly("PRESCRIPTION_AI_SAVE_DRAFT",
                "PRESCRIPTION_AI_SAVE_REVIEW", "PRESCRIPTION_AI_CONFIRM");
        assertThat(keys.getAllValues()).containsExactly("agent:pa-13:rx:draft", "agent:pa-13:rx:review",
                "agent:pa-13:rx:confirm");
    }

    private AiSavePrescriptionReviewRequest reviewRequest(Long version, String aiRisk, String ddiRisk,
            boolean degraded, String aiRecordId) {
        return new AiSavePrescriptionReviewRequest(doctorActor(DOCTOR_STAFF_ID), PRESCRIPTION_ID, version,
                aiRecordId, aiRisk, ddiRisk, degraded, "建议按说明书使用", "未发现相互作用风险",
                "{\"summary\":\"ok\"}");
    }

    private Prescription draftPrescription(Long version) {
        Prescription prescription = new Prescription();
        ReflectionTestUtils.setField(prescription, "id", PRESCRIPTION_ID);
        ReflectionTestUtils.setField(prescription, "version", version);
        prescription.setPrescriptionNo("RX1500");
        prescription.setStatus(PrescriptionStatus.DRAFT);
        prescription.setVisitCaseId(VISIT_CASE_ID);
        prescription.setPatientId(100L);
        prescription.setDoctorStaffId(DOCTOR_STAFF_ID);
        prescription.setDepartmentId(2L);
        prescription.setRegistrationId(900L);
        prescription.setTotalAmount(new BigDecimal("25.00"));
        prescription.setConfirmedAiReviewId(null);
        return prescription;
    }

    private PrescriptionAiReviewRecord reviewRecord(Long id, Long prescriptionId,
            PrescriptionAiReviewStatus status, String riskLevel, Long version) {
        PrescriptionAiReviewRecord record = new PrescriptionAiReviewRecord();
        ReflectionTestUtils.setField(record, "id", id);
        record.setPrescriptionId(prescriptionId);
        record.setPrescriptionVersion(version);
        record.setReviewStatus(status);
        record.setRiskLevel(riskLevel);
        record.setReviewedAt(java.time.LocalDateTime.now());
        return record;
    }

    private InternalActorEnvelope doctorActor(Long staffId) {
        return new InternalActorEnvelope(20L, "DOCTOR", staffId, null, 100L, staffId, "default");
    }

    private InternalActorEnvelope patientActor() {
        return new InternalActorEnvelope(10L, "PATIENT", null, 100L, 100L, null, "default");
    }
}
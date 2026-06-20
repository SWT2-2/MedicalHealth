package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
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
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentReadModel;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.prescription.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.prescription.dto.ConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.prescription.dto.CreateAiReviewRequest;
import com.neusoft.cloudclinic.prescription.dto.CreatePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionItemRequest;
import com.neusoft.cloudclinic.prescription.dto.WithdrawPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.prescription.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionAiReviewRecordRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionPaymentReadModelRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class PrescriptionApplicationServiceTest {

    private final PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
    private final PrescriptionItemRepository itemRepository = mock(PrescriptionItemRepository.class);
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository = mock(PrescriptionAiReviewRecordRepository.class);
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository = mock(PrescriptionPaymentReadModelRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final PrescriptionOutboxEventPublisher outboxEventPublisher = mock(PrescriptionOutboxEventPublisher.class);
    private final PrescriptionOutboxDispatcher outboxDispatcher = mock(PrescriptionOutboxDispatcher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final PrescriptionApplicationService service = new PrescriptionApplicationService(
            prescriptionRepository, itemRepository, aiReviewRecordRepository, paymentReadModelRepository,
            inboxEventRepository, outboxEventPublisher, outboxDispatcher, billingServiceClient, aiSceneClient, idempotencyService,
            new ObjectMapper());

    @BeforeEach
    void executeIdempotentSuppliers() {
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
        when(aiSceneClient.invoke(any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(new AiSceneClient.AiSceneInvokeResponse(301L, "AIR301", "PRESCRIPTION_REVIEW",
                        "SUCCEEDED", "SPRING_AI", "rx-review-v1", true,
                        Map.of("riskLevel", "LOW", "suggestions", List.of("可确认"),
                                "interactionWarnings", "无相互作用"),
                        List.of(), Map.of()));
    }

    @Test
    void createDraftPersistsItemsAndTotals() {
        when(prescriptionRepository.save(any(Prescription.class))).thenAnswer(invocation -> {
            Prescription saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });
        when(itemRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());

        var response = service.createDraft(doctorUser(), draftRequest());

        assertThat(response.status()).isEqualTo(PrescriptionStatus.DRAFT);
        assertThat(response.totalAmount()).isEqualByComparingTo("28.00");
        assertThat(response.items()).hasSize(1);
        verify(prescriptionRepository).save(any(Prescription.class));
        verify(itemRepository).saveAll(any());
    }

    @Test
    void createDraftRequiresDoctorOrAdminIdentity() {
        assertThatThrownBy(() -> service.createDraft(patientUser(), draftRequest()))
                .isInstanceOf(BusinessException.class);

        verify(prescriptionRepository, never()).save(any());
        verify(itemRepository, never()).saveAll(any());
    }

    @Test
    void getPrescriptionAllowsPatientOrOwningDoctor() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());

        var patientView = service.getPrescription(patientUser(), 101L);
        var doctorView = service.getPrescription(doctorUser(), 101L);

        assertThat(patientView.id()).isEqualTo(101L);
        assertThat(doctorView.id()).isEqualTo(101L);
    }

    @Test
    void getPrescriptionRejectsUnrelatedPatientOrDoctor() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.getPrescription(otherPatientUser(), 101L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getPrescription(otherDoctorUser(), 101L))
                .isInstanceOf(BusinessException.class);

        verify(itemRepository, never()).findByPrescriptionIdOrderByIdAsc(any());
    }

    @Test
    void createOrUpdateAiReviewProducesReadyRecordAndSupportsCheckCompatibility() {
        Prescription prescription = prescription(101L, 0L, PrescriptionStatus.DRAFT);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(101L)).thenReturn(List.of());
        when(aiReviewRecordRepository.save(any(PrescriptionAiReviewRecord.class))).thenAnswer(invocation -> {
            PrescriptionAiReviewRecord saved = invocation.getArgument(0);
            assertThat(saved.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
            ReflectionTestUtils.setField(saved, "id", 201L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });

        var review = service.createOrUpdateAiReview(doctorUser(), 101L, new CreateAiReviewRequest(101L, null, "LOW",
                "可确认", "无相互作用", "{}"));

        assertThat(review.reviewStatus()).isEqualTo(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        assertThat(review.prescriptionId()).isEqualTo(101L);
        assertThat(review.rawResult()).contains("AIR301");
    }

    @Test
    void createOrUpdateAiReviewRequiresOwningDoctorOrAdmin() {
        Prescription prescription = prescription(101L, 0L, PrescriptionStatus.DRAFT);
        prescription.setDoctorStaffId(302L);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.createOrUpdateAiReview(doctorUser(), 101L,
                new CreateAiReviewRequest(101L, null, "LOW", "可确认", "无相互作用", "{}")))
                .isInstanceOf(BusinessException.class);

        verify(aiSceneClient, never()).invoke(any(), any(), any(), any(), any(), any(), anyBoolean());
        verify(aiReviewRecordRepository, never()).save(any());
    }

    @Test
    void confirmRequiresMatchedReadyReview() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        PrescriptionAiReviewRecord record = reviewRecord(201L, 101L, 1L, PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(201L)).thenReturn(Optional.of(record));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());
        when(paymentReadModelRepository.save(any(PrescriptionPaymentReadModel.class))).thenAnswer(invocation -> {
            PrescriptionPaymentReadModel saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });
        when(billingServiceClient.createPrescriptionBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(71001L, "UNPAID", true));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));

        var confirmed = service.confirm(doctorUser(), 101L, new ConfirmPrescriptionRequest(201L, null, null));

        assertThat(confirmed.status()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(confirmed.chargeBillId()).isEqualTo(71001L);
        assertThat(record.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.CONFIRMED_BOUND);
        verify(billingServiceClient).createPrescriptionBill(any(), any());
        verify(outboxEventPublisher).publish(eq("PrescriptionConfirmedEvent"), eq("Prescription"), eq(101L),
                eq(1L), eq("prescription.confirmed.v1"), anyMap());
    }

    @Test
    void confirmRejectsMissingOrMismatchedReview() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(doctorUser(), 101L,
                new ConfirmPrescriptionRequest(999L, null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI_REVIEW_REQUIRED");
    }

    @Test
    void confirmRequiresOwningDoctorOrAdmin() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        prescription.setDoctorStaffId(302L);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.confirm(doctorUser(), 101L,
                new ConfirmPrescriptionRequest(201L, null, null)))
                .isInstanceOf(BusinessException.class);

        verify(aiReviewRecordRepository, never()).findById(any());
        verify(billingServiceClient, never()).createPrescriptionBill(any(), any());
    }

    @Test
    void confirmRejectsHighRiskReviewWithoutManualOverrideBasis() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        PrescriptionAiReviewRecord record = reviewRecord(201L, 101L, 1L, PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setRiskLevel("HIGH");
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(201L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.confirm(doctorUser(), 101L,
                new ConfirmPrescriptionRequest(201L, "   ", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI_HIGH_RISK_OVERRIDE_REQUIRED");

        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.DRAFT);
        assertThat(prescription.getConfirmedAiReviewId()).isNull();
        assertThat(prescription.getManualOverrideReason()).isNull();
        assertThat(record.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        verify(paymentReadModelRepository, never()).save(any());
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), anyMap());
    }

    @Test
    void confirmHighRiskReviewPersistsManualOverrideAndPublishesAuditPayload() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        PrescriptionAiReviewRecord record = reviewRecord(201L, 101L, 1L, PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setRiskLevel("CRITICAL");
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(aiReviewRecordRepository.findById(201L)).thenReturn(Optional.of(record));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());
        when(paymentReadModelRepository.save(any(PrescriptionPaymentReadModel.class))).thenAnswer(invocation -> {
            PrescriptionPaymentReadModel saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 301L);
            return saved;
        });
        when(billingServiceClient.createPrescriptionBill(any(), any()))
                .thenReturn(new CreateChargeBillResult(71001L, "UNPAID", true));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));

        var confirmed = service.confirm(doctorUser(), 101L,
                new ConfirmPrescriptionRequest(201L, " 药师已复核，可短期使用 ", " APPROVAL-20260618 "));

        assertThat(confirmed.status()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(confirmed.manualOverrideReason()).isEqualTo("药师已复核，可短期使用");
        assertThat(confirmed.approvalReference()).isEqualTo("APPROVAL-20260618");
        assertThat(prescription.getManualOverrideReason()).isEqualTo("药师已复核，可短期使用");
        assertThat(prescription.getApprovalReference()).isEqualTo("APPROVAL-20260618");
        assertThat(record.getReviewStatus()).isEqualTo(PrescriptionAiReviewStatus.CONFIRMED_BOUND);

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outboxEventPublisher).publish(eq("PrescriptionConfirmedEvent"), eq("Prescription"), eq(101L),
                eq(1L), eq("prescription.confirmed.v1"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue())
                .containsEntry("confirmedAiReviewId", 201L)
                .containsEntry("aiReviewRecordId", 201L)
                .containsEntry("aiReviewRiskLevel", "CRITICAL")
                .containsEntry("aiReviewStatus", "CONFIRMED_BOUND")
                .containsEntry("manualOverrideReason", "药师已复核，可短期使用")
                .containsEntry("approvalReference", "APPROVAL-20260618");
    }

    @Test
    void withdrawRejectsDraftAndPaidPrescription() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.DRAFT);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));

        assertThatThrownBy(() -> service.withdraw(doctorUser(), 101L,
                new WithdrawPrescriptionRequest("误开"), "wd-key-1", "trace-withdraw"))
                .isInstanceOf(BusinessException.class);

        prescription.setStatus(PrescriptionStatus.PAID);
        assertThatThrownBy(() -> service.withdraw(doctorUser(), 101L,
                new WithdrawPrescriptionRequest("误开"), "wd-key-2", "trace-withdraw"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void withdrawConfirmedUnpaidCancelsBillingThenPublishesWithdrawnEvent() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        prescription.setDoctorStaffId(301L);
        prescription.setChargeBillId(71001L);
        PrescriptionPaymentReadModel payment = unpaidPayment(101L, 71001L);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(payment));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(billingServiceClient.cancelUnpaidChargeBill(71001L, "患者暂不取药",
                "trace-withdraw", "wd-key-ok"))
                .thenReturn(new CancelChargeBillResult(71001L, "CANCELLED", true));

        var response = service.withdraw(doctorUser(), 101L, new WithdrawPrescriptionRequest("患者暂不取药"),
                "wd-key-ok", "trace-withdraw");

        assertThat(response.status()).isEqualTo(PrescriptionStatus.WITHDRAWN);
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.WITHDRAWN);
        assertThat(prescription.getWithdrawReason()).isEqualTo("患者暂不取药");
        assertThat(prescription.getCompensationStatus()).isNull();
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outboxEventPublisher).publish(eq("PrescriptionWithdrawnEvent"), eq("Prescription"), eq(101L),
                eq(1L), eq("prescription.withdrawn.v1"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue())
                .containsEntry("prescriptionId", 101L)
                .containsEntry("patientId", 1001L)
                .containsEntry("visitCaseId", 80001L)
                .containsEntry("doctorStaffId", 301L)
                .containsEntry("chargeBillId", 71001L)
                .containsEntry("withdrawReason", "患者暂不取药")
                .containsEntry("sourceCommandId", "wd-key-ok")
                .containsEntry("traceId", "trace-withdraw");
    }

    @Test
    void withdrawBillingCancelFailureKeepsStateAndRecordsCompensation() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        prescription.setDoctorStaffId(301L);
        prescription.setChargeBillId(71001L);
        PrescriptionPaymentReadModel payment = unpaidPayment(101L, 71001L);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(payment));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(billingServiceClient.cancelUnpaidChargeBill(71001L, "取消失败",
                "trace-withdraw", "wd-key-fail"))
                .thenReturn(new CancelChargeBillResult(71001L, "UNKNOWN", false));

        var response = service.withdraw(doctorUser(), 101L, new WithdrawPrescriptionRequest("取消失败"),
                "wd-key-fail", "trace-withdraw");

        assertThat(response.status()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(prescription.getStatus()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(prescription.getCompensationStatus()).isEqualTo("PENDING");
        assertThat(prescription.getCompensationAction()).isEqualTo("CANCEL_UNPAID_CHARGE_BILL");
        assertThat(prescription.getCompensationContext()).contains("\"chargeBillId\":71001");
        verify(outboxEventPublisher, never()).publish(eq("PrescriptionWithdrawnEvent"), any(), any(), any(), any(), anyMap());
    }

    @Test
    void withdrawWithoutChargeBillRecordsWaitCompensation() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        prescription.setDoctorStaffId(301L);
        PrescriptionPaymentReadModel payment = unpaidPayment(101L, null);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(payment));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));

        var response = service.withdraw(doctorUser(), 101L, new WithdrawPrescriptionRequest("待建单撤回"),
                "wd-key-wait", "trace-withdraw");

        assertThat(response.status()).isEqualTo(PrescriptionStatus.CONFIRMED);
        assertThat(prescription.getCompensationStatus()).isEqualTo("PENDING");
        assertThat(prescription.getCompensationAction()).isEqualTo("WAIT_CHARGE_BILL_BEFORE_WITHDRAW");
        verify(billingServiceClient, never()).cancelUnpaidChargeBill(any(), any(), any(), any());
        verify(outboxEventPublisher, never()).publish(eq("PrescriptionWithdrawnEvent"), any(), any(), any(), any(), anyMap());
    }

    @Test
    void retryWithdrawCompensationCancelsBillAndPublishesOnce() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        prescription.setDoctorStaffId(301L);
        prescription.setChargeBillId(71001L);
        prescription.setWithdrawReason("重试撤回");
        prescription.setCompensationStatus("PENDING");
        prescription.setCompensationAction("CANCEL_UNPAID_CHARGE_BILL");
        PrescriptionPaymentReadModel payment = unpaidPayment(101L, 71001L);
        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(payment));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(billingServiceClient.cancelUnpaidChargeBill(71001L, "重试撤回", null,
                "prescription-withdraw-retry:101"))
                .thenReturn(new CancelChargeBillResult(71001L, "CANCELLED", true));

        var response = service.retryWithdrawCompensation(101L);
        var duplicate = service.retryWithdrawCompensation(101L);

        assertThat(response.status()).isEqualTo(PrescriptionStatus.WITHDRAWN);
        assertThat(duplicate.status()).isEqualTo(PrescriptionStatus.WITHDRAWN);
        assertThat(prescription.getCompensationStatus()).isNull();
        verify(outboxEventPublisher).publish(eq("PrescriptionWithdrawnEvent"), eq("Prescription"), eq(101L),
                eq(1L), eq("prescription.withdrawn.v1"), anyMap());
    }

    @Test
    void applyPaymentSucceededUpdatesReadModelAndPublishesPaidEvent() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        PrescriptionPaymentReadModel payment = new PrescriptionPaymentReadModel();
        ReflectionTestUtils.setField(payment, "id", 301L);
        payment.setPrescriptionId(101L);
        payment.setPaymentStatus(PrescriptionPaymentStatus.UNPAID);

        when(prescriptionRepository.findById(101L)).thenReturn(Optional.of(prescription));
        when(paymentReadModelRepository.findByPaymentRecordId(820101L)).thenReturn(Optional.of(payment));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(payment));

        var paid = service.applyPaymentSucceeded(new ApplyPaymentSucceededEventRequest("evt", 820101L, 810101L,
                "PRESCRIPTION", 101L, 1001L, new BigDecimal("28.00"), LocalDateTime.now(), "trace-rx"));

        assertThat(paid.status()).isEqualTo(PrescriptionStatus.PAID);
        assertThat(payment.getPaymentStatus()).isEqualTo(PrescriptionPaymentStatus.PAID);
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(outboxEventPublisher).publish(eq("PrescriptionPaidEvent"), eq("Prescription"), eq(101L),
                eq(1L), eq("prescription.paid.v1"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue()).containsEntry("traceId", "trace-rx");
        verify(outboxDispatcher).dispatchNewEvents();
    }

    @Test
    void applyPaymentSucceededRejectsWrongBusinessType() {
        assertThatThrownBy(() -> service.applyPaymentSucceeded(new ApplyPaymentSucceededEventRequest("evt", 820101L,
                810101L, "TREATMENT", 101L, 1001L, BigDecimal.TEN, LocalDateTime.now(), "trace-rx")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void listMineRequiresPatientIdentity() {
        assertThatThrownBy(() -> service.listMine(null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void listDoctorHistoryReturnsPrescriptionsWithBoundAiReview() {
        Prescription prescription = prescription(101L, 1L, PrescriptionStatus.CONFIRMED);
        prescription.setDoctorStaffId(301L);
        prescription.setConfirmedAiReviewId(201L);
        PrescriptionAiReviewRecord review = reviewRecord(201L, 101L, 1L,
                PrescriptionAiReviewStatus.CONFIRMED_BOUND);
        review.setRiskLevel("MEDIUM");
        review.setMedicationSuggestions("短期对症用药");
        review.setInteractionWarnings("留意胃肠道反应");

        when(prescriptionRepository.findByDoctorStaffIdAndPatientIdOrderByCreatedAtDesc(301L, 1001L))
                .thenReturn(List.of(prescription));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(101L)).thenReturn(List.of(item(1L, 101L)));
        when(paymentReadModelRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());
        when(aiReviewRecordRepository.findById(201L)).thenReturn(Optional.of(review));

        var history = service.listDoctorHistory(doctorUser(), 1001L, null);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).confirmedAiReviewId()).isEqualTo(201L);
        assertThat(history.get(0).aiReview()).isNotNull();
        assertThat(history.get(0).aiReview().riskLevel()).isEqualTo("MEDIUM");
        assertThat(history.get(0).aiReview().interactionWarnings()).isEqualTo("留意胃肠道反应");
    }

    @Test
    void listDoctorHistoryRequiresDoctorIdentity() {
        assertThatThrownBy(() -> service.listDoctorHistory(null, null, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.listDoctorHistory(patientUser(), null, null))
                .isInstanceOf(BusinessException.class);
    }

    private CreatePrescriptionDraftRequest draftRequest() {
        return new CreatePrescriptionDraftRequest(90011L, 80001L, 70001L, 1001L, 12L,
                "上呼吸道感染", 501L, List.of(new PrescriptionItemRequest(6101L, "阿莫西林胶囊",
                "0.5g", "口服", "每日三次", 3, 2, new BigDecimal("14.00"), "饭后服用")));
    }

    private Prescription prescription(Long id, Long version, PrescriptionStatus status) {
        Prescription prescription = new Prescription();
        ReflectionTestUtils.setField(prescription, "id", id);
        ReflectionTestUtils.setField(prescription, "version", version);
        prescription.setPrescriptionNo("RX" + id);
        prescription.setStatus(status);
        prescription.setVisitCaseId(80001L);
        prescription.setPatientId(1001L);
        prescription.setDoctorStaffId(301L);
        prescription.setTotalAmount(new BigDecimal("28.00"));
        prescription.setMedicalOrderId(90011L);
        prescription.setRegistrationId(70001L);
        return prescription;
    }

    private PrescriptionAiReviewRecord reviewRecord(Long id, Long prescriptionId, Long version,
            PrescriptionAiReviewStatus status) {
        PrescriptionAiReviewRecord record = new PrescriptionAiReviewRecord();
        ReflectionTestUtils.setField(record, "id", id);
        ReflectionTestUtils.setField(record, "version", 0L);
        record.setPrescriptionId(prescriptionId);
        record.setPrescriptionVersion(version);
        record.setReviewStatus(status);
        record.setReviewedAt(LocalDateTime.now());
        return record;
    }

    private PrescriptionItem item(Long id, Long prescriptionId) {
        PrescriptionItem item = new PrescriptionItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setPrescriptionId(prescriptionId);
        item.setDrugName("阿莫西林胶囊");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("14.00"));
        item.setAmount(new BigDecimal("28.00"));
        return item;
    }

    private PrescriptionPaymentReadModel unpaidPayment(Long prescriptionId, Long chargeBillId) {
        PrescriptionPaymentReadModel payment = new PrescriptionPaymentReadModel();
        ReflectionTestUtils.setField(payment, "id", 301L);
        payment.setPrescriptionId(prescriptionId);
        payment.setChargeBillId(chargeBillId);
        payment.setPaymentStatus(PrescriptionPaymentStatus.UNPAID);
        return payment;
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo otherDoctorUser() {
        return new CurrentUserInfo(4L, "DOCTOR", Set.of("DOCTOR"), null,
                302L, 12L, 22L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(3L, "PATIENT", Set.of("PATIENT"), 1001L,
                null, null, null, "default", 1L, 1L);
    }

    private CurrentUserInfo otherPatientUser() {
        return new CurrentUserInfo(5L, "PATIENT", Set.of("PATIENT"), 1002L,
                null, null, null, "default", 1L, 1L);
    }
}

package com.neusoft.cloudclinic.prescription.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewRecord;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentReadModel;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionRefundStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.prescription.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.prescription.dto.ConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateAiReviewRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.prescription.dto.CreatePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionAiReviewResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionItemRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionItemResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionPaymentResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.prescription.dto.WithdrawPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.prescription.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionAiReviewRecordRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionPaymentReadModelRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrescriptionApplicationService {

    private static final String BUSINESS_TYPE = "PRESCRIPTION";

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository itemRepository;
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository;
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository;
    private final InboxEventRepository inboxEventRepository;
    private final PrescriptionOutboxEventPublisher outboxEventPublisher;
    private final PrescriptionOutboxDispatcher outboxDispatcher;
    private final BillingServiceClient billingServiceClient;
    private final OutpatientServiceClient outpatientServiceClient;
    private final AiSceneClient aiSceneClient;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public PrescriptionApplicationService(PrescriptionRepository prescriptionRepository,
            PrescriptionItemRepository itemRepository,
            PrescriptionAiReviewRecordRepository aiReviewRecordRepository,
            PrescriptionPaymentReadModelRepository paymentReadModelRepository,
            InboxEventRepository inboxEventRepository,
            PrescriptionOutboxEventPublisher outboxEventPublisher,
            PrescriptionOutboxDispatcher outboxDispatcher,
            BillingServiceClient billingServiceClient, OutpatientServiceClient outpatientServiceClient,
            AiSceneClient aiSceneClient, IdempotencyService idempotencyService,
            ObjectMapper objectMapper) {
        this.prescriptionRepository = prescriptionRepository;
        this.itemRepository = itemRepository;
        this.aiReviewRecordRepository = aiReviewRecordRepository;
        this.paymentReadModelRepository = paymentReadModelRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.outboxDispatcher = outboxDispatcher;
        this.billingServiceClient = billingServiceClient;
        this.outpatientServiceClient = outpatientServiceClient;
        this.aiSceneClient = aiSceneClient;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PrescriptionResponse createDraft(CurrentUserInfo currentUser, CreatePrescriptionDraftRequest request) {
        requirePrescriptionCreationAccess(currentUser);
        VisitCaseSnapshot visitCase = requireMatchingVisitCase(currentUser, request);
        Prescription prescription = new Prescription();
        prescription.setPrescriptionNo("RX" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        prescription.setStatus(PrescriptionStatus.DRAFT);
        prescription.setMedicalOrderId(request.medicalOrderId());
        prescription.setVisitCaseId(request.visitCaseId());
        prescription.setRegistrationId(visitCase.registrationId());
        prescription.setPatientId(request.patientId());
        prescription.setDoctorStaffId(staffId(currentUser));
        prescription.setDepartmentId(visitCase.departmentId());
        prescription.setDiagnosisSummary(request.diagnosisSummary());
        prescription.setTemplateId(request.templateId());
        prescription.setTotalAmount(totalAmount(request.items()));
        prescriptionRepository.save(prescription);

        List<PrescriptionItem> items = request.items().stream()
                .map(item -> toItem(prescription.getId(), item))
                .toList();
        itemRepository.saveAll(items);
        return toResponse(prescription, items);
    }

    @Transactional(readOnly = true)
    public PrescriptionResponse getPrescription(CurrentUserInfo currentUser, Long prescriptionId) {
        Prescription prescription = requirePrescription(prescriptionId);
        requirePrescriptionReadAccess(currentUser, prescription);
        return toResponse(prescription, items(prescriptionId));
    }

    @Transactional(readOnly = true)
    public List<PrescriptionResponse> listMine(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        List<Prescription> prescriptions;
        if ("PATIENT".equals(currentUser.getActiveRole()) && currentUser.getPatientId() != null) {
            prescriptions = prescriptionRepository.findByPatientIdOrderByCreatedAtDesc(currentUser.getPatientId());
        } else if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null) {
            prescriptions = prescriptionRepository.findByDoctorStaffIdOrderByCreatedAtDesc(currentUser.getStaffId());
        } else if ("ADMIN".equals(currentUser.getActiveRole())) {
            prescriptions = prescriptionRepository.findAllByOrderByCreatedAtDesc();
        } else {
            throw new BusinessException(ErrorCode.FORBIDDEN, "current role cannot list prescriptions");
        }
        return prescriptions.stream()
                .map(prescription -> toResponse(prescription, items(prescription.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PrescriptionResponse> listDoctorHistory(CurrentUserInfo currentUser, Long patientId, Long visitCaseId) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (!"DOCTOR".equals(currentUser.getActiveRole()) && !"ADMIN".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        List<Prescription> prescriptions;
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            if (visitCaseId != null) {
                prescriptions = prescriptionRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId);
            } else if (patientId != null) {
                prescriptions = prescriptionRepository.findByPatientIdOrderByCreatedAtDesc(patientId);
            } else {
                prescriptions = prescriptionRepository.findAllByOrderByCreatedAtDesc();
            }
        } else if (visitCaseId != null) {
            Long doctorStaffId = requireDoctorStaffId(currentUser);
            prescriptions = prescriptionRepository.findByDoctorStaffIdAndVisitCaseIdOrderByCreatedAtDesc(
                    doctorStaffId, visitCaseId);
        } else if (patientId != null) {
            Long doctorStaffId = requireDoctorStaffId(currentUser);
            prescriptions = prescriptionRepository.findByDoctorStaffIdAndPatientIdOrderByCreatedAtDesc(
                    doctorStaffId, patientId);
        } else {
            Long doctorStaffId = requireDoctorStaffId(currentUser);
            prescriptions = prescriptionRepository.findByDoctorStaffIdOrderByCreatedAtDesc(doctorStaffId);
        }
        return prescriptions.stream()
                .map(prescription -> toResponse(prescription, items(prescription.getId())))
                .toList();
    }

    @Transactional
    public PrescriptionAiReviewResponse createOrUpdateAiReview(CurrentUserInfo currentUser, Long prescriptionId,
            CreateAiReviewRequest request) {
        if (prescriptionId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "prescriptionId is required");
        }
        Prescription prescription = requirePrescription(prescriptionId);
        requirePrescriptionDecisionAccess(currentUser, prescription);
        requireStatus(prescription, PrescriptionStatus.DRAFT);
        PrescriptionAiReviewRecord record = request.reviewRecordId() == null
                ? createAiReviewRecord(prescription)
                : aiReviewRecordRepository.findById(request.reviewRecordId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!prescription.getId().equals(record.getPrescriptionId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "review record does not belong to prescription");
        }
        if (!prescription.getVersion().equals(record.getPrescriptionVersion())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "AI_REVIEW_REQUIRED: prescription version changed");
        }
        List<PrescriptionItem> prescriptionItems = items(prescriptionId);
        AiSceneClient.AiSceneInvokeResponse aiResponse = invokeAiReviewWithFallback(prescription, prescriptionItems,
                request);
        Map<String, Object> result = aiResponse.result();
        record.setReviewStatus(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setRiskLevel(blankToDefault(text(result, "riskLevel", request.riskLevel()), "LOW"));
        record.setMedicationSuggestions(blankToDefault(text(result, "medicationSuggestions",
                text(result, "suggestions", request.medicationSuggestions())), "AI审核通过，可由医生确认后使用。"));
        record.setInteractionWarnings(blankToDefault(text(result, "interactionWarnings",
                text(result, "warnings", request.interactionWarnings())), "未发现明确药物相互作用风险。"));
        record.setRawResult(writeAiReviewRaw(aiResponse, request.rawResult()));
        record.setReviewedAt(LocalDateTime.now());
        return toAiReviewResponse(record);
    }

    private AiSceneClient.AiSceneInvokeResponse invokeAiReviewWithFallback(Prescription prescription,
            List<PrescriptionItem> prescriptionItems, CreateAiReviewRequest request) {
        try {
            return aiSceneClient.invoke("PRESCRIPTION_REVIEW", BUSINESS_TYPE,
                    String.valueOf(prescription.getId()), prescription.getPatientId(),
                    prescription.getDoctorStaffId(), aiReviewInput(prescription, prescriptionItems, request));
        } catch (RuntimeException ex) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("riskLevel", blankToDefault(request.riskLevel(), "LOW"));
            result.put("medicationSuggestions", blankToDefault(request.medicationSuggestions(),
                    "AI服务暂不可用，已进入降级审核；请医生根据诊断、过敏史和药品说明人工复核。"));
            result.put("interactionWarnings", blankToDefault(request.interactionWarnings(),
                    "AI服务暂不可用，未完成自动相互作用检测，请人工核对后确认。"));
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("fallback", true);
            metadata.put("fallbackReason", ex.getClass().getSimpleName());
            metadata.put("fallbackMessage", ex.getMessage() == null ? "" : ex.getMessage());
            return new AiSceneClient.AiSceneInvokeResponse(null, null, "PRESCRIPTION_REVIEW", "FAILED_FALLBACK",
                    "FALLBACK", "fallback-prescription-review-v1", false, result,
                    List.of("AI服务暂不可用，已使用医生输入和规则提示生成降级审核记录。"), metadata);
        }
    }

    private Map<String, Object> aiReviewInput(Prescription prescription, List<PrescriptionItem> items,
            CreateAiReviewRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prescription", prescriptionPayload(prescription, items));
        input.put("doctorProvidedReviewContext", Map.of(
                "riskLevel", request.riskLevel() == null ? "" : request.riskLevel(),
                "medicationSuggestions", request.medicationSuggestions() == null ? "" : request.medicationSuggestions(),
                "interactionWarnings", request.interactionWarnings() == null ? "" : request.interactionWarnings(),
                "rawResult", request.rawResult() == null ? "" : request.rawResult()));
        return input;
    }

    private String writeAiReviewRaw(AiSceneClient.AiSceneInvokeResponse response, String fallbackRaw) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("aiRecordId", response.aiRecordId());
        raw.put("aiRecordNo", response.aiRecordNo());
        raw.put("status", response.status());
        raw.put("mode", response.mode());
        raw.put("promptVersion", response.promptVersion());
        raw.put("ragHit", response.ragHit());
        raw.put("result", response.result());
        raw.put("warnings", response.warnings());
        raw.put("doctorProvidedRawResult", fallbackRaw);
        try {
            return objectMapper.writeValueAsString(raw);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI review serialize failed");
        }
    }

    @Transactional
    public PrescriptionResponse confirm(CurrentUserInfo currentUser, Long prescriptionId,
            ConfirmPrescriptionRequest request) {
        Prescription prescription = requirePrescription(prescriptionId);
        requirePrescriptionDecisionAccess(currentUser, prescription);
        requireStatus(prescription, PrescriptionStatus.DRAFT);
        PrescriptionAiReviewRecord record = aiReviewRecordRepository.findById(request.aiReviewRecordId())
                .orElseThrow(() -> aiReviewRequired("missing ai review record"));
        if (!prescription.getId().equals(record.getPrescriptionId())
                || record.getReviewStatus() != PrescriptionAiReviewStatus.READY_FOR_CONFIRM
                || !prescription.getVersion().equals(record.getPrescriptionVersion())) {
            throw aiReviewRequired("review record is not READY_FOR_CONFIRM for current prescription version");
        }
        String manualOverrideReason = trimToNull(request.manualOverrideReason());
        String approvalReference = trimToNull(request.approvalReference());
        requireManualOverrideForHighRisk(record, manualOverrideReason, approvalReference);

        var bill = billingServiceClient.createPrescriptionBill(new CreateChargeBillCommand(
                BUSINESS_TYPE, prescription.getId(), prescription.getPatientId(), prescription.getTotalAmount(),
                "处方费用", prescription.getMedicalOrderId(), prescription.getVisitCaseId(),
                prescription.getRegistrationId(), null, prescription.getDoctorStaffId(), null,
                prescription.getDepartmentId(), null, "prescription:" + prescription.getId()), UUID.randomUUID().toString());
        if (bill.chargeBillId() == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "处方账单创建失败，请稍后重试确认处方");
        }

        prescription.setStatus(PrescriptionStatus.CONFIRMED);
        prescription.setConfirmedAt(LocalDateTime.now());
        prescription.setConfirmedAiReviewId(record.getId());
        prescription.setManualOverrideReason(manualOverrideReason);
        prescription.setApprovalReference(approvalReference);
        record.setReviewStatus(PrescriptionAiReviewStatus.CONFIRMED_BOUND);
        record.setBoundAt(prescription.getConfirmedAt());

        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByPrescriptionId(prescriptionId)
                .orElseGet(() -> createUnpaidPaymentReadModel(prescriptionId));
        prescription.setChargeBillId(bill.chargeBillId());
        payment.setChargeBillId(bill.chargeBillId());
        publishPrescriptionConfirmed(prescription, record, items(prescriptionId), payment);
        return toResponse(prescription, items(prescriptionId));
    }

    @Transactional
    public PrescriptionResponse withdraw(CurrentUserInfo currentUser, Long prescriptionId,
            WithdrawPrescriptionRequest request, String idempotencyKey, String traceId) {
        WithdrawPrescriptionRequest safeRequest = request == null ? new WithdrawPrescriptionRequest(null) : request;
        return idempotencyService.execute(idempotencyKey, "PRESCRIPTION_WITHDRAW",
                "prescription:" + prescriptionId + ":operator:" + idempotencyPrincipal(currentUser),
                safeRequest, PrescriptionResponse.class,
                () -> withdrawPrescription(currentUser, prescriptionId, safeRequest, idempotencyKey, traceId));
    }

    private PrescriptionResponse withdrawPrescription(CurrentUserInfo currentUser, Long prescriptionId,
            WithdrawPrescriptionRequest request, String idempotencyKey, String traceId) {
        Prescription prescription = requirePrescription(prescriptionId);
        requireWithdrawAccess(currentUser, prescription);
        requireWithdrawableUnpaidConfirmed(prescription);
        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByPrescriptionId(prescriptionId)
                .orElseGet(() -> createUnpaidPaymentReadModel(prescriptionId));
        if (payment.getPaymentStatus() == PrescriptionPaymentStatus.PAID || prescription.getStatus() == PrescriptionStatus.PAID) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "paid prescription must use refund path");
        }
        Long chargeBillId = firstNonNull(prescription.getChargeBillId(), payment.getChargeBillId());
        String reason = trimToNull(request.reason());
        prescription.setWithdrawReason(reason);
        if (chargeBillId == null) {
            markCompensation(prescription, "WAIT_CHARGE_BILL_BEFORE_WITHDRAW", Map.of(
                    "prescriptionId", prescription.getId(),
                    "patientId", prescription.getPatientId(),
                    "withdrawReason", reason == null ? "" : reason,
                    "idempotencyKey", idempotencyKey == null ? "" : idempotencyKey,
                    "traceId", traceId == null ? "" : traceId));
            return toResponse(prescription, items(prescriptionId));
        }
        CancelChargeBillResult result;
        try {
            result = billingServiceClient.cancelUnpaidChargeBill(chargeBillId, reason, traceId, idempotencyKey);
        } catch (RuntimeException e) {
            markCompensation(prescription, "CANCEL_UNPAID_CHARGE_BILL", Map.of(
                    "prescriptionId", prescription.getId(),
                    "chargeBillId", chargeBillId,
                    "withdrawReason", reason == null ? "" : reason,
                    "idempotencyKey", idempotencyKey == null ? "" : idempotencyKey,
                    "traceId", traceId == null ? "" : traceId,
                    "error", e.getClass().getSimpleName()));
            return toResponse(prescription, items(prescriptionId));
        }
        if (!"CANCELLED".equals(result.status())) {
            markCompensation(prescription, "CANCEL_UNPAID_CHARGE_BILL", Map.of(
                    "prescriptionId", prescription.getId(),
                    "chargeBillId", chargeBillId,
                    "withdrawReason", reason == null ? "" : reason,
                    "idempotencyKey", idempotencyKey == null ? "" : idempotencyKey,
                    "traceId", traceId == null ? "" : traceId,
                    "billStatus", result.status()));
            return toResponse(prescription, items(prescriptionId));
        }
        return completeWithdraw(prescription, payment, chargeBillId, reason, idempotencyKey, traceId,
                "prescription-api");
    }

    @Transactional
    public PrescriptionResponse retryWithdrawCompensation(Long prescriptionId) {
        Prescription prescription = requirePrescription(prescriptionId);
        if (prescription.getStatus() == PrescriptionStatus.WITHDRAWN) {
            clearCompensation(prescription);
            return toResponse(prescription, items(prescriptionId));
        }
        if (!"PENDING".equals(prescription.getCompensationStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "prescription has no pending compensation");
        }
        if (!"WAIT_CHARGE_BILL_BEFORE_WITHDRAW".equals(prescription.getCompensationAction())
                && !"CANCEL_UNPAID_CHARGE_BILL".equals(prescription.getCompensationAction())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "unsupported compensation action");
        }
        prescription.setCompensationRetryCount((prescription.getCompensationRetryCount() == null
                ? 0 : prescription.getCompensationRetryCount()) + 1);
        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByPrescriptionId(prescriptionId)
                .orElseGet(() -> createUnpaidPaymentReadModel(prescriptionId));
        Long chargeBillId = firstNonNull(prescription.getChargeBillId(), payment.getChargeBillId());
        if (chargeBillId == null) {
            prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            return toResponse(prescription, items(prescriptionId));
        }
        String reason = trimToNull(prescription.getWithdrawReason());
        CancelChargeBillResult result = billingServiceClient.cancelUnpaidChargeBill(chargeBillId, reason, null,
                "prescription-withdraw-retry:" + prescription.getId());
        if ("CANCELLED".equals(result.status())) {
            return completeWithdraw(prescription, payment, chargeBillId, reason,
                    "prescription-withdraw-retry:" + prescription.getId(), null, "prescription-compensation");
        }
        prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
        return toResponse(prescription, items(prescriptionId));
    }

    private PrescriptionResponse completeWithdraw(Prescription prescription, PrescriptionPaymentReadModel payment,
            Long chargeBillId, String reason, String sourceCommandId, String traceId, String operatorSource) {
        if (prescription.getStatus() == PrescriptionStatus.WITHDRAWN) {
            return toResponse(prescription, items(prescription.getId()));
        }
        requireWithdrawableUnpaidConfirmed(prescription);
        prescription.setStatus(PrescriptionStatus.WITHDRAWN);
        prescription.setWithdrawnAt(LocalDateTime.now());
        prescription.setWithdrawReason(reason);
        prescription.setChargeBillId(chargeBillId);
        payment.setChargeBillId(chargeBillId);
        aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(prescription.getId()).stream()
                .filter(record -> record.getReviewStatus() == PrescriptionAiReviewStatus.READY_FOR_CONFIRM)
                .forEach(record -> record.setReviewStatus(PrescriptionAiReviewStatus.SUPERSEDED));
        publishPrescriptionWithdrawn(prescription, payment, reason, sourceCommandId, traceId, operatorSource);
        clearCompensation(prescription);
        return toResponse(prescription, items(prescription.getId()));
    }

    @Transactional
    public PrescriptionResponse applyPaymentSucceeded(ApplyPaymentSucceededEventRequest request) {
        if (!BUSINESS_TYPE.equals(request.businessType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported prescription payment type");
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId());
        Prescription prescription = requirePrescription(request.businessId());
        if (prescription.getStatus() == PrescriptionStatus.PAID) {
            return toResponse(prescription, items(prescription.getId()));
        }
        requireStatus(prescription, PrescriptionStatus.CONFIRMED);

        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByPaymentRecordId(request.paymentRecordId())
                .or(() -> paymentReadModelRepository.findByChargeBillId(request.chargeBillId()))
                .or(() -> paymentReadModelRepository.findByPrescriptionId(prescription.getId()))
                .orElseGet(() -> createUnpaidPaymentReadModel(prescription.getId()));
        payment.setChargeBillId(request.chargeBillId());
        payment.setPaymentRecordId(request.paymentRecordId());
        payment.setPaymentStatus(PrescriptionPaymentStatus.PAID);
        payment.setPaidAmount(request.paidAmount() == null ? prescription.getTotalAmount() : request.paidAmount());
        payment.setPaidAt(request.paidAt() == null ? LocalDateTime.now() : request.paidAt());

        prescription.setStatus(PrescriptionStatus.PAID);
        prescription.setChargeBillId(request.chargeBillId());
        prescription.setPaidAt(payment.getPaidAt());
        publishPrescriptionPaid(prescription, payment, items(prescription.getId()), request.traceId());
        outboxDispatcher.dispatchNewEvents();
        return toResponse(prescription, items(prescription.getId()));
    }

    @Transactional
    public PrescriptionResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        if (!BUSINESS_TYPE.equals(request.businessType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported prescription refund type");
        }
        if (isDuplicateEvent(request.eventId())) {
            return toResponse(requirePrescription(request.businessId()), items(request.businessId()));
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId(),
                request.eventType(), "prescription.apply-refund-terminal");
        Prescription prescription = requirePrescription(request.businessId());
        if (!prescription.getPatientId().equals(request.patientId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "refund event patient mismatch");
        }
        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByChargeBillId(request.chargeBillId())
                .or(() -> request.paymentRecordId() == null
                        ? java.util.Optional.empty()
                        : paymentReadModelRepository.findByPaymentRecordId(request.paymentRecordId()))
                .or(() -> paymentReadModelRepository.findByPrescriptionId(prescription.getId()))
                .orElseGet(() -> createUnpaidPaymentReadModel(prescription.getId()));
        payment.setChargeBillId(request.chargeBillId());
        payment.setPaymentRecordId(request.paymentRecordId());
        payment.setRefundRecordId(request.refundId());
        payment.setRefundedAmount(request.amount());
        payment.setRefundedAt(LocalDateTime.now());
        payment.setRefundSourceEventId(request.eventId());
        if ("RefundSucceededEvent".equals(request.eventType())) {
            payment.setRefundStatus(PrescriptionRefundStatus.REFUNDED);
            prescription.setStatus(PrescriptionStatus.REFUNDED);
            publishPrescriptionRefundCompleted(prescription, payment, request);
            return toResponse(prescription, items(prescription.getId()));
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())) {
            payment.setRefundStatus(PrescriptionRefundStatus.MANUAL_CLOSED);
            publishPrescriptionRefundManualClosed(prescription, payment, request);
            return toResponse(prescription, items(prescription.getId()));
        }
        if ("RefundRejectedEvent".equals(request.eventType())) {
            payment.setRefundStatus(PrescriptionRefundStatus.REJECTED);
            publishPrescriptionRefundNotCompleted(prescription, payment, request);
            return toResponse(prescription, items(prescription.getId()));
        }
        if ("RefundFailedEvent".equals(request.eventType())) {
            payment.setRefundStatus(PrescriptionRefundStatus.FAILED);
            publishPrescriptionRefundNotCompleted(prescription, payment, request);
            return toResponse(prescription, items(prescription.getId()));
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId) {
        recordInboxIfNew(eventId, aggregateId, traceId,
                "PaymentSucceededEvent", "prescription.apply-payment-succeeded");
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId,
            String eventType, String handlerName) {
        if (eventId == null || eventId.isBlank()
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId, handlerName)) {
            return;
        }
        InboxEvent inbox = new InboxEvent();
        inbox.setEventId(eventId);
        inbox.setEventType(eventType);
        inbox.setHandlerName(handlerName);
        inbox.setSourceService("billing-service");
        inbox.setAggregateId(String.valueOf(aggregateId));
        inbox.setAggregateVersion(1);
        inbox.setStatus(InboxStatus.PROCESSED);
        inbox.setRetryCount(0);
        inbox.setProcessedAt(LocalDateTime.now());
        inbox.setTraceId(traceId);
        inbox.setManualSkip(false);
        inboxEventRepository.save(inbox);
    }

    private boolean isDuplicateEvent(String eventId) {
        return eventId != null && !eventId.isBlank()
                && (inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "prescription.apply-payment-succeeded")
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "prescription.apply-refund-terminal"));
    }

    private PrescriptionAiReviewRecord createAiReviewRecord(Prescription prescription) {
        aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(prescription.getId()).stream()
                .filter(record -> record.getReviewStatus() == PrescriptionAiReviewStatus.READY_FOR_CONFIRM)
                .forEach(record -> record.setReviewStatus(PrescriptionAiReviewStatus.SUPERSEDED));
        PrescriptionAiReviewRecord record = new PrescriptionAiReviewRecord();
        record.setPrescriptionId(prescription.getId());
        record.setPrescriptionVersion(prescription.getVersion());
        record.setReviewStatus(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setReviewedAt(LocalDateTime.now());
        return aiReviewRecordRepository.save(record);
    }

    private PrescriptionPaymentReadModel createUnpaidPaymentReadModel(Long prescriptionId) {
        PrescriptionPaymentReadModel payment = new PrescriptionPaymentReadModel();
        payment.setPrescriptionId(prescriptionId);
        payment.setPaymentStatus(PrescriptionPaymentStatus.UNPAID);
        return paymentReadModelRepository.save(payment);
    }

    private Prescription requirePrescription(Long prescriptionId) {
        return prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void requireStatus(Prescription prescription, PrescriptionStatus expected) {
        if (prescription.getStatus() != expected) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private void requireWithdrawableUnpaidConfirmed(Prescription prescription) {
        if (prescription.getStatus() != PrescriptionStatus.CONFIRMED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only confirmed unpaid prescriptions can be withdrawn");
        }
    }

    private void requireWithdrawAccess(CurrentUserInfo currentUser, Prescription prescription) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null
                && currentUser.getStaffId().equals(prescription.getDoctorStaffId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private void requirePrescriptionCreationAccess(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors can create prescriptions");
    }

    private VisitCaseSnapshot requireMatchingVisitCase(CurrentUserInfo currentUser, CreatePrescriptionDraftRequest request) {
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(request.visitCaseId());
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        if (!java.util.Objects.equals(visitCase.patientId(), request.patientId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "prescription patient does not match visit case");
        }
        if (request.registrationId() != null && !java.util.Objects.equals(visitCase.registrationId(), request.registrationId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "prescription registration does not match visit case");
        }
        if (request.departmentId() != null && !java.util.Objects.equals(visitCase.departmentId(), request.departmentId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "prescription department does not match visit case");
        }
        if (!"ADMIN".equals(currentUser.getActiveRole())
                && !java.util.Objects.equals(visitCase.doctorStaffId(), currentUser.getStaffId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "doctor can only prescribe for own visit cases");
        }
        return visitCase;
    }

    private Long requireDoctorStaffId(CurrentUserInfo currentUser) {
        if (currentUser.getStaffId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return currentUser.getStaffId();
    }

    private void requirePrescriptionDecisionAccess(CurrentUserInfo currentUser, Prescription prescription) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null
                && currentUser.getStaffId().equals(prescription.getDoctorStaffId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "doctors can only review and confirm their own prescriptions");
    }

    private void requirePrescriptionReadAccess(CurrentUserInfo currentUser, Prescription prescription) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("PATIENT".equals(currentUser.getActiveRole()) && currentUser.getPatientId() != null
                && currentUser.getPatientId().equals(prescription.getPatientId())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null
                && currentUser.getStaffId().equals(prescription.getDoctorStaffId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "prescription can only be read by the patient or doctor");
    }

    private String idempotencyPrincipal(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            return "anonymous";
        }
        return currentUser.getActiveRole() + ":" + currentUser.getAccountId() + ":" + currentUser.getPatientId()
                + ":" + currentUser.getStaffId() + ":" + currentUser.getProfileId() + ":"
                + currentUser.getDepartmentId();
    }

    private Long firstNonNull(Long first, Long second) {
        return first == null ? second : first;
    }

    private void markCompensation(Prescription prescription, String action, Map<String, Object> context) {
        prescription.setCompensationStatus("PENDING");
        prescription.setCompensationAction(action);
        try {
            prescription.setCompensationContext(objectMapper.writeValueAsString(context));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "failed to serialize compensation context");
        }
        prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
        if (prescription.getCompensationRetryCount() == null) {
            prescription.setCompensationRetryCount(0);
        }
    }

    private void clearCompensation(Prescription prescription) {
        prescription.setCompensationStatus(null);
        prescription.setCompensationAction(null);
        prescription.setCompensationContext(null);
        prescription.setNextCompensationRetryAt(null);
    }

    private BusinessException aiReviewRequired(String detail) {
        return new BusinessException(ErrorCode.STATE_CONFLICT, "AI_REVIEW_REQUIRED: " + detail);
    }

    private void requireManualOverrideForHighRisk(PrescriptionAiReviewRecord record, String manualOverrideReason,
            String approvalReference) {
        if (isHighRisk(record.getRiskLevel()) && manualOverrideReason == null && approvalReference == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "AI_HIGH_RISK_OVERRIDE_REQUIRED: manualOverrideReason or approvalReference is required");
        }
    }

    private boolean isHighRisk(String riskLevel) {
        if (riskLevel == null) {
            return false;
        }
        String normalized = riskLevel.trim().toUpperCase(Locale.ROOT);
        return "HIGH".equals(normalized) || "CRITICAL".equals(normalized);
    }

    private BigDecimal totalAmount(List<PrescriptionItemRequest> items) {
        return items.stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private PrescriptionItem toItem(Long prescriptionId, PrescriptionItemRequest request) {
        PrescriptionItem item = new PrescriptionItem();
        item.setPrescriptionId(prescriptionId);
        item.setDrugId(request.drugId());
        item.setDrugName(request.drugName());
        item.setDosage(request.dosage());
        item.setUsageMethod(request.usageMethod());
        item.setFrequency(request.frequency());
        item.setDurationDays(request.durationDays());
        item.setQuantity(request.quantity());
        item.setUnitPrice(request.unitPrice());
        item.setAmount(request.unitPrice().multiply(BigDecimal.valueOf(request.quantity())));
        item.setRemarks(request.remarks());
        return item;
    }

    private List<PrescriptionItem> items(Long prescriptionId) {
        return itemRepository.findByPrescriptionIdOrderByIdAsc(prescriptionId);
    }

    private Long staffId(CurrentUserInfo currentUser) {
        return currentUser == null ? null : currentUser.getStaffId();
    }

    private Long departmentId(CurrentUserInfo currentUser) {
        return currentUser == null ? null : currentUser.getDepartmentId();
    }

    private String blankToDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private String text(Map<String, Object> values, String key, String fallback) {
        Object value = values.get(key);
        if (value instanceof List<?> list) {
            String joined = list.stream().map(Object::toString).filter(item -> !item.isBlank())
                    .reduce((left, right) -> left + "；" + right).orElse("");
            return joined.isBlank() ? fallback : joined;
        }
        String text = value == null ? null : value.toString();
        return text == null || text.isBlank() ? fallback : text;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void publishPrescriptionConfirmed(Prescription prescription, PrescriptionAiReviewRecord aiReviewRecord,
            List<PrescriptionItem> items, PrescriptionPaymentReadModel payment) {
        Map<String, Object> payload = prescriptionPayload(prescription, items);
        payload.put("aiReviewRecordId", aiReviewRecord.getId());
        payload.put("aiReviewRecordVersion", aiReviewRecord.getVersion());
        payload.put("aiReviewRiskLevel", aiReviewRecord.getRiskLevel());
        payload.put("aiReviewStatus", aiReviewRecord.getReviewStatus().name());
        payload.put("paymentReadModelId", payment.getId());
        payload.put("billingBusinessType", BUSINESS_TYPE);
        outboxEventPublisher.publish("PrescriptionConfirmedEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.confirmed.v1", payload);
    }

    private void publishPrescriptionPaid(Prescription prescription, PrescriptionPaymentReadModel payment,
            List<PrescriptionItem> items, String traceId) {
        Map<String, Object> payload = prescriptionPayload(prescription, items);
        payload.put("chargeBillId", payment.getChargeBillId());
        payload.put("paymentRecordId", payment.getPaymentRecordId());
        payload.put("paidAmount", payment.getPaidAmount());
        payload.put("paidAt", payment.getPaidAt().toString());
        payload.put("traceId", traceId);
        outboxEventPublisher.publish("PrescriptionPaidEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.paid.v1", payload);
    }

    private void publishPrescriptionWithdrawn(Prescription prescription, PrescriptionPaymentReadModel payment,
            String reason, String sourceCommandId, String traceId, String operatorSource) {
        Map<String, Object> payload = prescriptionPayload(prescription, items(prescription.getId()));
        payload.put("chargeBillId", payment.getChargeBillId());
        payload.put("withdrawReason", reason);
        payload.put("operatorSource", operatorSource);
        payload.put("sourceService", "prescription-service");
        payload.put("sourceCommandId", sourceCommandId);
        payload.put("traceId", traceId);
        payload.put("billingBusinessType", BUSINESS_TYPE);
        outboxEventPublisher.publish("PrescriptionWithdrawnEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.withdrawn.v1", payload);
    }

    private void publishPrescriptionRefundCompleted(Prescription prescription, PrescriptionPaymentReadModel payment,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = prescriptionPayload(prescription, items(prescription.getId()));
        payload.put("chargeBillId", payment.getChargeBillId());
        payload.put("paymentRecordId", payment.getPaymentRecordId());
        payload.put("refundRecordId", payment.getRefundRecordId());
        payload.put("refundStatus", payment.getRefundStatus().name());
        payload.put("refundedAmount", payment.getRefundedAmount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PrescriptionRefundCompletedEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.refund.completed.v1", payload);
    }

    private void publishPrescriptionRefundManualClosed(Prescription prescription, PrescriptionPaymentReadModel payment,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = prescriptionPayload(prescription, items(prescription.getId()));
        payload.put("chargeBillId", payment.getChargeBillId());
        payload.put("paymentRecordId", payment.getPaymentRecordId());
        payload.put("refundRecordId", payment.getRefundRecordId());
        payload.put("refundStatus", payment.getRefundStatus().name());
        payload.put("refundedAmount", payment.getRefundedAmount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PrescriptionRefundManualClosedEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.refund.manual-closed.v1", payload);
    }

    private void publishPrescriptionRefundNotCompleted(Prescription prescription, PrescriptionPaymentReadModel payment,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = prescriptionPayload(prescription, items(prescription.getId()));
        payload.put("chargeBillId", payment.getChargeBillId());
        payload.put("paymentRecordId", payment.getPaymentRecordId());
        payload.put("refundRecordId", payment.getRefundRecordId());
        payload.put("refundStatus", payment.getRefundStatus().name());
        payload.put("refundedAmount", payment.getRefundedAmount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PrescriptionRefundNotCompletedEvent", "Prescription", prescription.getId(),
                prescription.getVersion(), "prescription.refund.not-completed.v1", payload);
    }

    private Map<String, Object> prescriptionPayload(Prescription prescription, List<PrescriptionItem> items) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("prescriptionId", prescription.getId());
        payload.put("prescriptionNo", prescription.getPrescriptionNo());
        payload.put("medicalOrderId", prescription.getMedicalOrderId());
        payload.put("visitCaseId", prescription.getVisitCaseId());
        payload.put("registrationId", prescription.getRegistrationId());
        payload.put("patientId", prescription.getPatientId());
        payload.put("doctorStaffId", prescription.getDoctorStaffId());
        payload.put("departmentId", prescription.getDepartmentId());
        payload.put("totalAmount", prescription.getTotalAmount());
        payload.put("confirmedAiReviewId", prescription.getConfirmedAiReviewId());
        payload.put("manualOverrideReason", prescription.getManualOverrideReason());
        payload.put("approvalReference", prescription.getApprovalReference());
        payload.put("chargeBillId", prescription.getChargeBillId());
        payload.put("items", items.stream().map(this::toItemResponse).toList());
        return payload;
    }

    private PrescriptionResponse toResponse(Prescription prescription, List<PrescriptionItem> items) {
        PrescriptionPaymentResponse payment = paymentReadModelRepository.findByPrescriptionId(prescription.getId())
                .map(this::toPaymentResponse)
                .orElse(null);
        return new PrescriptionResponse(prescription.getId(), prescription.getPrescriptionNo(),
                prescription.getStatus(), prescription.getMedicalOrderId(), prescription.getVisitCaseId(),
                prescription.getRegistrationId(), prescription.getPatientId(), prescription.getDoctorStaffId(),
                prescription.getDepartmentId(), prescription.getDiagnosisSummary(), prescription.getTemplateId(),
                prescription.getTotalAmount(), prescription.getConfirmedAiReviewId(),
                prescription.getManualOverrideReason(), prescription.getApprovalReference(),
                prescription.getChargeBillId(), prescription.getWithdrawReason(), prescription.getCompensationStatus(),
                prescription.getCompensationAction(), prescription.getCompensationContext(),
                prescription.getCompensationRetryCount(), prescription.getNextCompensationRetryAt(),
                prescription.getConfirmedAt(), prescription.getWithdrawnAt(),
                prescription.getPaidAt(), prescription.getVersion(), items.stream().map(this::toItemResponse).toList(),
                payment, aiReviewResponse(prescription));
    }

    private PrescriptionItemResponse toItemResponse(PrescriptionItem item) {
        return new PrescriptionItemResponse(item.getId(), item.getDrugId(), item.getDrugName(), item.getDosage(),
                item.getUsageMethod(), item.getFrequency(), item.getDurationDays(), item.getQuantity(),
                item.getUnitPrice(), item.getAmount(), item.getRemarks());
    }

    private PrescriptionAiReviewResponse toAiReviewResponse(PrescriptionAiReviewRecord record) {
        return new PrescriptionAiReviewResponse(record.getId(), record.getPrescriptionId(),
                record.getPrescriptionVersion(), record.getReviewStatus(), record.getRiskLevel(),
                record.getMedicationSuggestions(), record.getInteractionWarnings(), record.getRawResult(),
                record.getReviewedAt(), record.getBoundAt(), record.getVersion());
    }

    private PrescriptionAiReviewResponse aiReviewResponse(Prescription prescription) {
        if (prescription.getConfirmedAiReviewId() != null) {
            return aiReviewRecordRepository.findById(prescription.getConfirmedAiReviewId())
                    .map(this::toAiReviewResponse)
                    .orElse(null);
        }
        return aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(prescription.getId()).stream()
                .findFirst()
                .map(this::toAiReviewResponse)
                .orElse(null);
    }

    private PrescriptionPaymentResponse toPaymentResponse(PrescriptionPaymentReadModel payment) {
        return new PrescriptionPaymentResponse(payment.getId(), payment.getChargeBillId(),
                payment.getPaymentRecordId(), payment.getPaymentStatus(), payment.getPaidAmount(), payment.getPaidAt(),
                payment.getRefundRecordId(), payment.getRefundStatus(), payment.getRefundedAmount(),
                payment.getRefundedAt(), payment.getRefundSourceEventId());
    }
}

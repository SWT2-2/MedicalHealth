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
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewRecord;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionAiReviewStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentReadModel;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionPaymentStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionRefundStatus;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyReturnCompletedEventRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.prescription.dto.AiConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.AiPrescriptionDraftResult;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionReviewRequest;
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
import com.neusoft.cloudclinic.prescription.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionAiReviewRecordRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionPaymentReadModelRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrescriptionApplicationService {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionApplicationService.class);
    private static final String BUSINESS_TYPE = "PRESCRIPTION";
    private static final int MAX_COMPENSATION_RETRIES = 20;

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository itemRepository;
    private final PrescriptionAiReviewRecordRepository aiReviewRecordRepository;
    private final PrescriptionPaymentReadModelRepository paymentReadModelRepository;
    private final InboxEventRepository inboxEventRepository;
    private final PrescriptionOutboxEventPublisher outboxEventPublisher;
    private final PrescriptionOutboxDispatcher outboxDispatcher;
    private final BillingServiceClient billingServiceClient;
    private final OutpatientServiceClient outpatientServiceClient;
    private final com.neusoft.cloudclinic.prescription.infrastructure.pharmacy.PharmacyServiceClient pharmacyServiceClient;
    private final CatalogServiceClient catalogServiceClient;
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
            com.neusoft.cloudclinic.prescription.infrastructure.pharmacy.PharmacyServiceClient pharmacyServiceClient,
            CatalogServiceClient catalogServiceClient,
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
        this.pharmacyServiceClient = pharmacyServiceClient;
        this.catalogServiceClient = catalogServiceClient;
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
        prescription.setTotalAmount(BigDecimal.ZERO);
        // Persist first: the primary key is generated by the database and prescription_item
        // requires the owning prescription id, so items must be built after this insert.
        prescriptionRepository.save(prescription);
        String traceId = UUID.randomUUID().toString();
        List<PrescriptionItem> items = new java.util.ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int lineNo = 0;
        for (PrescriptionItemRequest requestItem : request.items()) {
            lineNo++;
            CatalogServiceClient.MedicineSnapshot medicine = resolveMedicine(requestItem, traceId, lineNo);
            if (medicine == null || medicine.id() == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "药品“" + requestItem.drugName() + "”不在药品目录中，无法开具处方");
            }
            if (medicine.status() != null && !"ENABLED".equalsIgnoreCase(medicine.status())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "药品“" + requestItem.drugName() + "”已停用，无法开具处方");
            }
            PrescriptionItem item = toItem(prescription.getId(), requestItem, medicine);
            items.add(item);
            total = total.add(item.getAmount());
        }
        prescription.setTotalAmount(total);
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
        if (request.reviewRecordId() != null
                && record.getReviewStatus() != PrescriptionAiReviewStatus.READY_FOR_CONFIRM) {
            // A superseded/failed/confirmed record must not be revived by replaying its id.
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "AI_REVIEW_REQUIRED: review record is no longer active, please generate a new review");
        }
        List<PrescriptionItem> prescriptionItems = items(prescriptionId);
        // The internal AI call carries the real authenticated actor envelope and trace id, so the
        // ai-service review enricher can read the patient allergy history with the caller's real
        // identity instead of an anonymous / fabricated role.
        InternalActorEnvelope aiActor = new InternalActorEnvelope(currentUser.getAccountId(),
                currentUser.getActiveRole(), currentUser.getStaffId(), currentUser.getPatientId(),
                prescription.getPatientId(), prescription.getDoctorStaffId(), currentUser.getTenant());
        String aiTraceId = UUID.randomUUID().toString();
        AiSceneClient.AiSceneInvokeResponse aiResponse = invokeAiReviewWithFallback(prescription, prescriptionItems,
                request, aiActor, aiTraceId);
        Map<String, Object> result = aiResponse.result() == null ? Map.of() : aiResponse.result();
        boolean degraded = isDegradedReview(aiResponse, result);
        record.setReviewStatus(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        // The risk level is decided by the AI review only. A degraded/failed review is treated as
        // high risk so confirmation requires an explicit manual override instead of failing open.
        record.setRiskLevel(degraded
                ? "HIGH"
                : blankToDefault(text(result, "riskLevel", null), "UNKNOWN"));
        record.setMedicationSuggestions(blankToDefault(text(result, "medicationSuggestions",
                text(result, "suggestions", request.medicationSuggestions())), "AI审核通过，可由医生确认后使用。"));
        record.setInteractionWarnings(blankToDefault(text(result, "interactionWarnings",
                text(result, "warnings", request.interactionWarnings())), "未发现明确药物相互作用风险。"));
        record.setRawResult(writeAiReviewRaw(aiResponse, request.rawResult()));
        record.setReviewedAt(LocalDateTime.now());
        return toAiReviewResponse(record);
    }

    private AiSceneClient.AiSceneInvokeResponse invokeAiReviewWithFallback(Prescription prescription,
            List<PrescriptionItem> prescriptionItems, CreateAiReviewRequest request,
            InternalActorEnvelope actor, String traceId) {
        try {
            return aiSceneClient.invoke("PRESCRIPTION_REVIEW", BUSINESS_TYPE,
                    String.valueOf(prescription.getId()), prescription.getPatientId(),
                    prescription.getDoctorStaffId(), aiReviewInput(prescription, prescriptionItems, request),
                    actor, traceId);
        } catch (RuntimeException ex) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("riskLevel", "HIGH");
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

    private boolean isDegradedReview(AiSceneClient.AiSceneInvokeResponse response, Map<String, Object> result) {
        String status = response.status() == null ? "" : response.status().trim().toUpperCase(Locale.ROOT);
        String mode = response.mode() == null ? "" : response.mode().trim().toUpperCase(Locale.ROOT);
        boolean successfulStatus = "SUCCEEDED".equals(status) || "SUCCESS".equals(status)
                || "COMPLETED".equals(status);
        return !successfulStatus
                || "DEGRADED".equals(mode) || "FALLBACK".equals(mode)
                || Boolean.TRUE.equals(result.get("degraded"))
                || Boolean.TRUE.equals(result.get("manualFallback"));
    }

    private Map<String, Object> aiReviewInput(Prescription prescription, List<PrescriptionItem> items,
            CreateAiReviewRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prescription", prescriptionPayload(prescription, items));
        // Only free-text doctor notes are forwarded as context. The client must not be able to
        // inject a risk level or a pre-baked result into the prompt.
        input.put("doctorProvidedReviewContext", Map.of(
                "medicationSuggestions", request.medicationSuggestions() == null ? "" : request.medicationSuggestions(),
                "interactionWarnings", request.interactionWarnings() == null ? "" : request.interactionWarnings()));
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
        requireManualOverrideForHighRisk(record, manualOverrideReason);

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

    /**
     * Internal T4-3 read: every prescription of one visit. Access is gated by the trusted
     * {@link InternalActorEnvelope}, never by a caller supplied doctor id.
     */
    @Transactional(readOnly = true)
    public List<PrescriptionResponse> listByVisitForAi(InternalActorEnvelope actor, Long visitCaseId) {
        if (visitCaseId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId);
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        requireAiVisitCaseAccess(actor, visitCase);
        return prescriptionRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId).stream()
                .map(prescription -> toResponse(prescription, items(prescription.getId())))
                .toList();
    }

    /**
     * Internal T4-2 step 1: persist the AI drafted prescription. The patient/doctor/registration
     * are resolved from the visit case, and every unit price is overwritten with the catalog price.
     */
    @Transactional
    public AiPrescriptionDraftResult saveAiDraft(InternalActorEnvelope actor,
            AiSavePrescriptionDraftRequest request, String idempotencyKey) {
        if (request == null || request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        return idempotencyService.execute(idempotencyKey, "PRESCRIPTION_AI_SAVE_DRAFT",
                "visit:" + request.visitCaseId(), request, AiPrescriptionDraftResult.class,
                () -> doSaveAiDraft(actor, request));
    }

    private AiPrescriptionDraftResult doSaveAiDraft(InternalActorEnvelope actor,
            AiSavePrescriptionDraftRequest request) {
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(request.visitCaseId());
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        requireAiVisitCaseAccess(actor, visitCase);
        PrescriptionResponse draft = createDraft(aiDoctor(actor, visitCase.doctorStaffId(), visitCase.departmentId()),
                new CreatePrescriptionDraftRequest(request.medicalOrderId(), request.visitCaseId(),
                        visitCase.registrationId(), visitCase.patientId(), visitCase.departmentId(),
                        request.diagnosisSummary(), request.templateId(), request.items()));
        return new AiPrescriptionDraftResult(draft.id(), draft.prescriptionNo(), draft.version(), draft.status());
    }

    /**
     * Internal T4-2 step 2: persist the AI review record. The previous {@code READY_FOR_CONFIRM}
     * record on the same prescription is superseded, the exact prescription version is pinned and
     * the risk level is combined with the deterministic DDI risk. {@code ai-service} is never
     * called back from here.
     */
    @Transactional
    public PrescriptionAiReviewResponse saveAiReview(InternalActorEnvelope actor,
            AiSavePrescriptionReviewRequest request, String idempotencyKey) {
        if (request == null || request.prescriptionId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "prescriptionId is required");
        }
        return idempotencyService.execute(idempotencyKey, "PRESCRIPTION_AI_SAVE_REVIEW",
                "prescription:" + request.prescriptionId(), request, PrescriptionAiReviewResponse.class,
                () -> doSaveAiReview(actor, request));
    }

    private PrescriptionAiReviewResponse doSaveAiReview(InternalActorEnvelope actor,
            AiSavePrescriptionReviewRequest request) {
        if (request.aiRecordId() == null || request.aiRecordId().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "aiRecordId is required");
        }
        if (request.rawResult() == null || request.rawResult().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "rawResult is required");
        }
        Prescription prescription = requirePrescription(request.prescriptionId());
        requireAiPrescriptionAccess(actor, prescription);
        requireStatus(prescription, PrescriptionStatus.DRAFT);
        if (request.prescriptionVersion() == null
                || !request.prescriptionVersion().equals(prescription.getVersion())) {
            throw aiReviewRequired("prescription version changed since the review started");
        }
        // createAiReviewRecord supersedes every previous READY_FOR_CONFIRM record of this prescription.
        PrescriptionAiReviewRecord record = createAiReviewRecord(prescription);
        record.setPrescriptionVersion(prescription.getVersion());
        record.setReviewStatus(PrescriptionAiReviewStatus.READY_FOR_CONFIRM);
        record.setRiskLevel(resolveFinalRisk(request.deterministicDdiRisk(), request.riskLevel(), request.degraded()));
        record.setMedicationSuggestions(blankToDefault(request.medicationSuggestions(),
                "AI审核通过，可由医生确认后使用。"));
        record.setInteractionWarnings(blankToDefault(request.interactionWarnings(),
                "未发现明确药物相互作用风险。"));
        record.setRawResult(writeAiReviewBinding(request, record.getRiskLevel()));
        record.setReviewedAt(LocalDateTime.now());
        return toAiReviewResponse(record);
    }

    /**
     * Internal T4-2 step 3: confirm the AI reviewed prescription. Reuses the standard confirmation
     * rules, including the {@code manualOverrideReason} requirement for high risk / degraded reviews.
     */
    @Transactional
    public PrescriptionResponse confirmAi(InternalActorEnvelope actor, AiConfirmPrescriptionRequest request,
            String idempotencyKey) {
        if (request == null || request.prescriptionId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "prescriptionId is required");
        }
        return idempotencyService.execute(idempotencyKey, "PRESCRIPTION_AI_CONFIRM",
                "prescription:" + request.prescriptionId(), request, PrescriptionResponse.class,
                () -> doConfirmAi(actor, request));
    }

    private PrescriptionResponse doConfirmAi(InternalActorEnvelope actor, AiConfirmPrescriptionRequest request) {
        Prescription prescription = requirePrescription(request.prescriptionId());
        requireAiPrescriptionAccess(actor, prescription);
        PrescriptionAiReviewRecord record = aiReviewRecordRepository.findById(request.aiReviewRecordId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "AI review record not found"));
        if (!prescription.getId().equals(record.getPrescriptionId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "AI review record does not belong to this prescription");
        }
        return confirm(aiDoctor(actor, prescription.getDoctorStaffId(), prescription.getDepartmentId()),
                request.prescriptionId(), new ConfirmPrescriptionRequest(request.aiReviewRecordId(),
                        request.manualOverrideReason(), null));
    }

    private void requireAiVisitCaseAccess(InternalActorEnvelope actor, VisitCaseSnapshot visitCase) {
        String role = aiActorRole(actor);
        if ("PATIENT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "患者无权访问处方助手内部接口");
        }
        if ("DOCTOR".equals(role)) {
            if (actor.staffId() == null
                    || !java.util.Objects.equals(visitCase.doctorStaffId(), actor.staffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生只能操作本人接诊的处方");
            }
            return;
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetDoctorStaffId() == null
                    || !java.util.Objects.equals(visitCase.doctorStaffId(), actor.targetDoctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须显式指定接诊医生（targetDoctorStaffId）");
            }
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色不允许操作处方助手内部接口");
    }

    private void requireAiPrescriptionAccess(InternalActorEnvelope actor, Prescription prescription) {
        String role = aiActorRole(actor);
        if ("PATIENT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "患者无权访问处方助手内部接口");
        }
        if ("DOCTOR".equals(role)) {
            if (actor.staffId() == null
                    || !java.util.Objects.equals(prescription.getDoctorStaffId(), actor.staffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生只能操作本人开具的处方");
            }
            return;
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetDoctorStaffId() == null
                    || !java.util.Objects.equals(prescription.getDoctorStaffId(), actor.targetDoctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须显式指定开方医生（targetDoctorStaffId）");
            }
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色不允许操作处方助手内部接口");
    }

    private String aiActorRole(InternalActorEnvelope actor) {
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封（X-Actor-*）");
        }
        return actor.role().trim().toUpperCase(Locale.ROOT);
    }

    private CurrentUserInfo aiDoctor(InternalActorEnvelope actor, Long doctorStaffId, Long departmentId) {
        return new CurrentUserInfo(actor == null ? null : actor.accountId(), "DOCTOR",
                java.util.Set.of("DOCTOR"), null, doctorStaffId, departmentId, null,
                actor == null ? null : actor.tenantId(), 0L, 0L);
    }

    private String resolveFinalRisk(String deterministicDdiRisk, String aiRiskLevel, boolean degraded) {
        if (degraded) {
            // A degraded/failed AI review must never fail open: it is treated as HIGH risk so that
            // confirmation requires an explicit doctor override.
            return "HIGH";
        }
        return riskRank(deterministicDdiRisk) >= riskRank(aiRiskLevel)
                ? normalizeRisk(deterministicDdiRisk)
                : normalizeRisk(aiRiskLevel);
    }

    private int riskRank(String riskLevel) {
        String normalized = normalizeRisk(riskLevel);
        return switch (normalized) {
            case "LOW" -> 1;
            case "MEDIUM" -> 2;
            default -> 3;
        };
    }

    private String normalizeRisk(String riskLevel) {
        if (riskLevel == null || riskLevel.isBlank()) {
            return "UNKNOWN";
        }
        String text = riskLevel.trim().toUpperCase(Locale.ROOT);
        if (text.contains("CRITICAL") || text.contains("严重")) {
            return "CRITICAL";
        }
        if (text.contains("HIGH") || text.contains("高风险")) {
            return "HIGH";
        }
        if (text.contains("MEDIUM") || text.contains("中风险")) {
            return "MEDIUM";
        }
        if (text.contains("LOW") || text.contains("低风险")) {
            return "LOW";
        }
        return "UNKNOWN";
    }

    private String writeAiReviewBinding(AiSavePrescriptionReviewRequest request, String finalRisk) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("aiRecordId", request.aiRecordId());
        raw.put("degraded", request.degraded());
        raw.put("aiRiskLevel", normalizeRisk(request.riskLevel()));
        raw.put("deterministicDdiRisk", normalizeRisk(request.deterministicDdiRisk()));
        raw.put("finalRisk", finalRisk);
        raw.put("result", request.rawResult());
        try {
            return objectMapper.writeValueAsString(raw);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI review serialize failed");
        }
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
        int retryCount = (prescription.getCompensationRetryCount() == null
                ? 0 : prescription.getCompensationRetryCount()) + 1;
        prescription.setCompensationRetryCount(retryCount);
        if (retryCount > MAX_COMPENSATION_RETRIES) {
            markManualIntervention(prescription, "COMPENSATION_RETRY_EXHAUSTED", Map.of(
                    "prescriptionId", prescription.getId(),
                    "failedAction", prescription.getCompensationAction() == null
                            ? "" : prescription.getCompensationAction(),
                    "retryCount", retryCount));
            log.warn("Prescription compensation exceeded retry limit prescriptionId={} action={}",
                    prescription.getId(), prescription.getCompensationAction());
            return toResponse(prescription, items(prescriptionId));
        }
        if ("CANCEL_PHARMACY_DISPENSE".equals(prescription.getCompensationAction())) {
            try {
                var outcome = pharmacyServiceClient.cancelDispense(prescription.getId(), "处方退费补偿：取消发药",
                        compensationRefundRecordId(prescription), java.util.UUID.randomUUID().toString());
                if (outcome.alreadyDispensed()) {
                    markManualIntervention(prescription, "PHARMACY_RETURN_REQUIRED", Map.of(
                            "prescriptionId", prescription.getId(),
                            "returnTaskCreated", outcome.returnTaskCreated(),
                            "dispenseStatus", outcome.dispenseStatus() == null ? "" : outcome.dispenseStatus()));
                } else if (outcome.cancelled()) {
                    clearCompensation(prescription);
                } else {
                    log.warn("Pharmacy cancel-dispense retry inconclusive prescriptionId={} status={}",
                            prescription.getId(), outcome.dispenseStatus());
                    prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
                }
            } catch (RuntimeException ex) {
                log.warn("Pharmacy cancel-dispense compensation retry failed prescriptionId={}",
                        prescription.getId(), ex);
                prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            }
            return toResponse(prescription, items(prescriptionId));
        }
        if (!"WAIT_CHARGE_BILL_BEFORE_WITHDRAW".equals(prescription.getCompensationAction())
                && !"CANCEL_UNPAID_CHARGE_BILL".equals(prescription.getCompensationAction())) {
            // Persist a terminal marker so the scheduler stops re-reading this row.
            markManualIntervention(prescription, "COMPENSATION_UNSUPPORTED_ACTION", Map.of(
                    "prescriptionId", prescription.getId(),
                    "failedAction", prescription.getCompensationAction() == null
                            ? "" : prescription.getCompensationAction()));
            log.warn("Unsupported prescription compensation action prescriptionId={} action={}",
                    prescription.getId(), prescription.getCompensationAction());
            return toResponse(prescription, items(prescriptionId));
        }
        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByPrescriptionId(prescriptionId)
                .orElseGet(() -> createUnpaidPaymentReadModel(prescriptionId));
        Long chargeBillId = firstNonNull(prescription.getChargeBillId(), payment.getChargeBillId());
        if (chargeBillId == null) {
            prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            return toResponse(prescription, items(prescriptionId));
        }
        String reason = trimToNull(prescription.getWithdrawReason());
        CancelChargeBillResult result;
        try {
            result = billingServiceClient.cancelUnpaidChargeBill(chargeBillId, reason, null,
                    "prescription-withdraw-retry:" + prescription.getId());
        } catch (RuntimeException ex) {
            log.warn("Billing compensation retry failed prescriptionId={}", prescription.getId(), ex);
            prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            return toResponse(prescription, items(prescriptionId));
        }
        if ("CANCELLED".equals(result.status())) {
            try {
                return completeWithdraw(prescription, payment, chargeBillId, reason,
                        "prescription-withdraw-retry:" + prescription.getId(), null, "prescription-compensation");
            } catch (RuntimeException ex) {
                log.warn("Prescription withdraw compensation failed after bill cancellation prescriptionId={}",
                        prescription.getId(), ex);
                prescription.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
                return toResponse(prescription, items(prescriptionId));
            }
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
        prescription.setWithdrawnAt(LocalDateTime.now());
        prescription.setWithdrawReason(reason);
        prescription.setChargeBillId(chargeBillId);
        payment.setChargeBillId(chargeBillId);
        // Publish before flipping the status: if event publication fails, the retry must still see a
        // withdrawable prescription instead of committing WITHDRAWN without its event.
        publishPrescriptionWithdrawn(prescription, payment, reason, sourceCommandId, traceId, operatorSource);
        prescription.setStatus(PrescriptionStatus.WITHDRAWN);
        aiReviewRecordRepository.findByPrescriptionIdOrderByReviewedAtDesc(prescription.getId()).stream()
                .filter(record -> record.getReviewStatus() == PrescriptionAiReviewStatus.READY_FOR_CONFIRM)
                .forEach(record -> record.setReviewStatus(PrescriptionAiReviewStatus.SUPERSEDED));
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
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return toResponse(prescription, items(prescription.getId()));
    }

    @Transactional
    public PrescriptionResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        if (!BUSINESS_TYPE.equals(request.businessType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported prescription refund type");
        }
        Prescription prescription = requirePrescription(request.businessId());
        if (prescription.getChargeBillId() != null
                && !prescription.getChargeBillId().equals(request.chargeBillId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "refund event chargeBillId does not match the prescription charge bill");
        }
        if (isDuplicateEvent(request.eventId())) {
            return toResponse(prescription, items(request.businessId()));
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId(),
                request.eventType(), "prescription.apply-refund-terminal");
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
        payment.setRefundSourceEventId(request.eventId());
        if ("RefundSucceededEvent".equals(request.eventType())) {
            BigDecimal previousRefunded = payment.getRefundedAmount() == null
                    ? BigDecimal.ZERO : payment.getRefundedAmount();
            BigDecimal thisRefund = request.amount() == null ? BigDecimal.ZERO : request.amount();
            BigDecimal cumulativeRefunded = previousRefunded.add(thisRefund);
            payment.setRefundedAmount(cumulativeRefunded);
            payment.setRefundedAt(LocalDateTime.now());
            BigDecimal refundTarget = payment.getPaidAmount() != null
                    ? payment.getPaidAmount() : prescription.getTotalAmount();
            boolean fullyRefunded = refundTarget == null || refundTarget.signum() <= 0
                    || cumulativeRefunded.compareTo(refundTarget) >= 0;
            if (!fullyRefunded) {
                // Partial refunds keep the prescription (and its dispense flow) active.
                payment.setRefundStatus(PrescriptionRefundStatus.PARTIALLY_REFUNDED);
                publishPrescriptionRefundCompleted(prescription, payment, request);
                return toResponse(prescription, items(prescription.getId()));
            }
            payment.setRefundStatus(PrescriptionRefundStatus.REFUNDED);
            prescription.setStatus(PrescriptionStatus.REFUNDED);
            publishPrescriptionRefundCompleted(prescription, payment, request);
            cancelPharmacyDispense(prescription, request);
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

    @Transactional
    public PrescriptionResponse applyPharmacyReturnCompleted(ApplyPharmacyReturnCompletedEventRequest request) {
        Prescription prescription = requirePrescription(request.prescriptionId());
        if (!prescription.getPatientId().equals(request.patientId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "pharmacy return event patientId does not match the prescription patient");
        }
        if (prescription.getChargeBillId() != null
                && !prescription.getChargeBillId().equals(request.chargeBillId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "pharmacy return event chargeBillId does not match the prescription charge bill");
        }
        if (isDuplicateEvent(request.eventId())) {
            return toResponse(prescription, items(prescription.getId()));
        }
        recordInboxIfNew(request.eventId(), request.prescriptionId(), request.traceId(),
                "PharmacyReturnCompletedEvent", "prescription.apply-pharmacy-return-completed", "pharmacy-service");
        PrescriptionPaymentReadModel payment = paymentReadModelRepository.findByChargeBillId(request.chargeBillId())
                .or(() -> request.paymentRecordId() == null
                        ? java.util.Optional.empty()
                        : paymentReadModelRepository.findByPaymentRecordId(request.paymentRecordId()))
                .or(() -> paymentReadModelRepository.findByPrescriptionId(prescription.getId()))
                .orElseGet(() -> createUnpaidPaymentReadModel(prescription.getId()));
        payment.setChargeBillId(request.chargeBillId());
        if (request.paymentRecordId() != null) {
            payment.setPaymentRecordId(request.paymentRecordId());
        }
        if (request.refundRecordId() != null) {
            payment.setRefundRecordId(request.refundRecordId());
        }
        payment.setRefundSourceEventId(request.eventId());
        BigDecimal refundTarget = payment.getPaidAmount() != null
                ? payment.getPaidAmount() : prescription.getTotalAmount();
        payment.setRefundedAmount(refundTarget == null ? BigDecimal.ZERO : refundTarget);
        payment.setRefundedAt(request.completedAt() == null ? LocalDateTime.now() : request.completedAt());
        payment.setRefundStatus(PrescriptionRefundStatus.REFUNDED);
        prescription.setStatus(PrescriptionStatus.REFUNDED);
        return toResponse(prescription, items(prescription.getId()));
    }

    private void cancelPharmacyDispense(Prescription prescription, ApplyRefundTerminalEventRequest request) {
        try {
            var outcome = pharmacyServiceClient.cancelDispense(prescription.getId(),
                    "处方退费（退款单 " + request.refundId() + "）", request.refundId(), request.traceId());
            if (outcome.alreadyDispensed()) {
                // The drugs are already handed out: keep a terminal, visible task for the pharmacy
                // return flow instead of retrying the cancellation forever.
                markManualIntervention(prescription, "PHARMACY_RETURN_REQUIRED", Map.of(
                        "prescriptionId", prescription.getId(),
                        "refundRecordId", request.refundId() == null ? 0L : request.refundId(),
                        "returnTaskCreated", outcome.returnTaskCreated(),
                        "dispenseStatus", outcome.dispenseStatus() == null ? "" : outcome.dispenseStatus()));
                log.warn("Prescription refunded after dispense; pharmacy manual return required prescriptionId={}",
                        prescription.getId());
                return;
            }
            if (outcome.cancelled()) {
                if ("PHARMACY_RETURN_REQUIRED".equals(prescription.getCompensationAction())
                        || "CANCEL_PHARMACY_DISPENSE".equals(prescription.getCompensationAction())) {
                    clearCompensation(prescription);
                }
                return;
            }
            markCompensation(prescription, "CANCEL_PHARMACY_DISPENSE", Map.of(
                    "prescriptionId", prescription.getId(),
                    "refundRecordId", request.refundId() == null ? 0L : request.refundId(),
                    "dispenseStatus", outcome.dispenseStatus() == null ? "" : outcome.dispenseStatus()));
        } catch (RuntimeException ex) {
            // Money has already been refunded. The dispense order must be cancelled before the
            // patient can collect the drugs, so keep a retryable compensation marker.
            markCompensation(prescription, "CANCEL_PHARMACY_DISPENSE", Map.of(
                    "prescriptionId", prescription.getId(),
                    "refundRecordId", request.refundId() == null ? 0L : request.refundId(),
                    "error", ex.getClass().getSimpleName()));
        }
    }

    private Long compensationRefundRecordId(Prescription prescription) {
        if (prescription.getCompensationContext() == null) {
            return null;
        }
        try {
            var value = objectMapper.readTree(prescription.getCompensationContext()).get("refundRecordId");
            return value == null || value.isNull() ? null : value.asLong();
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    @Transactional(readOnly = true)
    public List<Long> dueCompensationIds() {
        return prescriptionRepository
                .findByCompensationStatusAndNextCompensationRetryAtBefore("PENDING", LocalDateTime.now().plusNanos(1))
                .stream().map(Prescription::getId).toList();
    }

    private void markManualIntervention(Prescription prescription, String action, Map<String, Object> context) {
        prescription.setCompensationStatus("MANUAL_REQUIRED");
        prescription.setCompensationAction(action);
        try {
            prescription.setCompensationContext(objectMapper.writeValueAsString(context));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "failed to serialize compensation context");
        }
        prescription.setNextCompensationRetryAt(null);
        if (prescription.getCompensationRetryCount() == null) {
            prescription.setCompensationRetryCount(0);
        }
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId) {
        recordInboxIfNew(eventId, aggregateId, traceId,
                "PaymentSucceededEvent", "prescription.apply-payment-succeeded");
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId,
            String eventType, String handlerName) {
        recordInboxIfNew(eventId, aggregateId, traceId, eventType, handlerName, "billing-service");
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId,
            String eventType, String handlerName, String sourceService) {
        if (eventId == null || eventId.isBlank()
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId, handlerName)) {
            return;
        }
        InboxEvent inbox = new InboxEvent();
        inbox.setEventId(eventId);
        inbox.setEventType(eventType);
        inbox.setHandlerName(handlerName);
        inbox.setSourceService(sourceService);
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
                        "prescription.apply-refund-terminal")
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "prescription.apply-pharmacy-return-completed"));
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

    private void requireManualOverrideForHighRisk(PrescriptionAiReviewRecord record, String manualOverrideReason) {
        if (!isHighRisk(record.getRiskLevel())) {
            return;
        }
        // approvalReference used to count as an override on its own, and the web client pre-filled
        // it, so the requirement was effectively empty. Only a substantive doctor reason counts now.
        if (manualOverrideReason == null || manualOverrideReason.length() < 4) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "AI_HIGH_RISK_OVERRIDE_REQUIRED: a manualOverrideReason of at least 4 characters is required");
        }
    }

    private boolean isHighRisk(String riskLevel) {
        if (riskLevel == null || riskLevel.isBlank()) {
            return true;
        }
        String normalized = riskLevel.trim().toUpperCase(Locale.ROOT);
        if (normalized.contains("HIGH") || normalized.contains("CRITICAL")
                || normalized.contains("高风险") || normalized.contains("严重")) {
            return true;
        }
        // Whitelist: only clearly low/medium risk levels may skip the manual override.
        return !("LOW".equals(normalized) || "MEDIUM".equals(normalized)
                || "低风险".equals(normalized) || "中风险".equals(normalized));
    }

    private CatalogServiceClient.MedicineSnapshot resolveMedicine(PrescriptionItemRequest item, String traceId,
            int lineNo) {
        String effectiveTraceId = traceId + "-" + lineNo;
        CatalogServiceClient.MedicineSnapshot medicine = catalogServiceClient.resolveMedicine(
                item.drugId(), item.drugName(), effectiveTraceId);
        if (medicine == null && item.drugId() != null && item.drugName() != null
                && !item.drugName().isBlank()) {
            // A historical/template drug id may no longer exist; fall back to the catalog name.
            medicine = catalogServiceClient.resolveMedicine(null, item.drugName(), effectiveTraceId + "-name");
        }
        return medicine;
    }

    private PrescriptionItem toItem(Long prescriptionId, PrescriptionItemRequest request,
            CatalogServiceClient.MedicineSnapshot medicine) {
        if (medicine.price() == null || medicine.price().signum() < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "药品目录缺少有效价格，暂不能开具：" + request.drugName());
        }
        BigDecimal unitPrice = medicine.price();
        PrescriptionItem item = new PrescriptionItem();
        item.setPrescriptionId(prescriptionId);
        item.setDrugId(medicine.id());
        item.setDrugName(blankToDefault(medicine.genericName(), request.drugName()));
        item.setDosage(request.dosage());
        item.setUsageMethod(request.usageMethod());
        item.setFrequency(request.frequency());
        item.setDurationDays(request.durationDays());
        item.setQuantity(request.quantity());
        // The price is authoritative from the medicine catalog; a client-supplied price is ignored.
        item.setUnitPrice(unitPrice);
        // Round each line to the persisted DECIMAL(12,2) scale before it enters the total so that the
        // order total can never drift from the sum of the stored line amounts.
        item.setAmount(unitPrice.multiply(BigDecimal.valueOf(request.quantity()))
                .setScale(2, RoundingMode.HALF_UP));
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

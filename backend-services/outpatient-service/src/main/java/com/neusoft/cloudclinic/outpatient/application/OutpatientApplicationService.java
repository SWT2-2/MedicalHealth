package com.neusoft.cloudclinic.outpatient.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.outpatient.domain.AiSuggestionDraft;
import com.neusoft.cloudclinic.outpatient.domain.AiSuggestionStatus;
import com.neusoft.cloudclinic.outpatient.domain.DiagnosisRecord;
import com.neusoft.cloudclinic.outpatient.domain.InitialConsultationRecord;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrder;
import com.neusoft.cloudclinic.outpatient.domain.MedicalOrderType;
import com.neusoft.cloudclinic.outpatient.domain.VisitCase;
import com.neusoft.cloudclinic.outpatient.domain.VisitCaseStatus;
import com.neusoft.cloudclinic.outpatient.dto.AiSuggestionDraftResponse;
import com.neusoft.cloudclinic.outpatient.dto.ApplyCaseArchivedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ApplyQueueChangedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ApplyRegistrationPaidEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ClinicalBundleResponse;
import com.neusoft.cloudclinic.outpatient.dto.ConfirmMedicalOrderRequest;
import com.neusoft.cloudclinic.outpatient.dto.CompleteRegistrationVisitCommand;
import com.neusoft.cloudclinic.outpatient.dto.CreateAiSuggestionDraftRequest;
import com.neusoft.cloudclinic.outpatient.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.outpatient.dto.DiagnosisResponse;
import com.neusoft.cloudclinic.outpatient.dto.InitialConsultationResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalRecordHomeResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalRecordHomeStatusResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalOrderResponse;
import com.neusoft.cloudclinic.outpatient.dto.PatientSummaryResponse;
import com.neusoft.cloudclinic.outpatient.dto.SaveDiagnosisRequest;
import com.neusoft.cloudclinic.outpatient.dto.SaveInitialConsultationRequest;
import com.neusoft.cloudclinic.outpatient.dto.VisitCaseResponse;
import com.neusoft.cloudclinic.outpatient.dto.VisitOverviewResponse;
import com.neusoft.cloudclinic.outpatient.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.registration.RegistrationServiceClient;
import com.neusoft.cloudclinic.outpatient.repository.AiSuggestionDraftRepository;
import com.neusoft.cloudclinic.outpatient.repository.DiagnosisRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.InitialConsultationRecordRepository;
import com.neusoft.cloudclinic.outpatient.repository.MedicalOrderRepository;
import com.neusoft.cloudclinic.outpatient.repository.VisitCaseRepository;
import com.neusoft.cloudclinic.outpatient.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.outpatient.infrastructure.catalog.CatalogServiceClient;
import com.fasterxml.jackson.core.type.TypeReference;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OutpatientApplicationService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final VisitCaseRepository visitCaseRepository;
    private final InitialConsultationRecordRepository initialRepository;
    private final DiagnosisRecordRepository diagnosisRepository;
    private final AiSuggestionDraftRepository aiSuggestionRepository;
    private final MedicalOrderRepository medicalOrderRepository;
    private final OutpatientOutboxEventPublisher outboxEventPublisher;
    private final BillingServiceClient billingServiceClient;
    private final CatalogServiceClient catalogServiceClient;
    private final PatientServiceClient patientServiceClient;
    private final RegistrationServiceClient registrationServiceClient;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;
    private final IdempotencyService idempotencyService;
    private final AiSceneClient aiSceneClient;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public OutpatientApplicationService(VisitCaseRepository visitCaseRepository,
            InitialConsultationRecordRepository initialRepository,
            DiagnosisRecordRepository diagnosisRepository,
            AiSuggestionDraftRepository aiSuggestionRepository,
            MedicalOrderRepository medicalOrderRepository,
            OutpatientOutboxEventPublisher outboxEventPublisher,
            BillingServiceClient billingServiceClient,
            CatalogServiceClient catalogServiceClient,
            PatientServiceClient patientServiceClient,
            RegistrationServiceClient registrationServiceClient,
            MedicalRecordArchiveReadinessClient archiveReadinessClient,
            IdempotencyService idempotencyService,
            AiSceneClient aiSceneClient,
            com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.visitCaseRepository = visitCaseRepository;
        this.initialRepository = initialRepository;
        this.diagnosisRepository = diagnosisRepository;
        this.aiSuggestionRepository = aiSuggestionRepository;
        this.medicalOrderRepository = medicalOrderRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.billingServiceClient = billingServiceClient;
        this.catalogServiceClient = catalogServiceClient;
        this.patientServiceClient = patientServiceClient;
        this.registrationServiceClient = registrationServiceClient;
        this.archiveReadinessClient = archiveReadinessClient;
        this.idempotencyService = idempotencyService;
        this.aiSceneClient = aiSceneClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public VisitCaseResponse applyRegistrationPaid(ApplyRegistrationPaidEventRequest request) {
        return visitCaseRepository.findByRegistrationId(request.registrationId())
                .map(visitCase -> {
                    archiveReadinessClient.markRegistrationPaymentCompleted(visitCase, request);
                    return toVisitCaseResponse(visitCase);
                })
                .orElseGet(() -> createVisitCase(request));
    }

    @Transactional
    public VisitCaseResponse applyQueueChanged(ApplyQueueChangedEventRequest request) {
        VisitCase visitCase = visitCaseRepository.findByRegistrationId(request.registrationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if ("CANCELLED".equals(request.status())) {
            // A cancelled registration must not leave a waiting visit case behind.
            if (visitCase.getStatus() != VisitCaseStatus.COMPLETED) {
                visitCase.setStatus(VisitCaseStatus.CANCELLED);
            }
        } else if ("IN_CONSULTATION".equals(request.status())
                && visitCase.getStatus() == VisitCaseStatus.WAITING) {
            visitCase.setStatus(VisitCaseStatus.IN_CONSULTATION);
        }
        return toVisitCaseResponse(visitCase);
    }

    @Transactional
    public VisitCaseResponse applyCaseArchived(ApplyCaseArchivedEventRequest request) {
        VisitCase visitCase = requireVisitCase(request.visitCaseId());
        if (visitCase.getStatus() == VisitCaseStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "cancelled visit case cannot be archived");
        }
        if (visitCase.getStatus() != VisitCaseStatus.COMPLETED) {
            visitCase.setStatus(VisitCaseStatus.COMPLETED);
            publishVisitCaseCompleted(visitCase, request);
        }
        boolean registrationCompleted = registrationServiceClient.completeVisit(new CompleteRegistrationVisitCommand(
                request.eventId(), visitCase.getRegistrationId(), visitCase.getId(),
                request.medicalRecordId(), request.archiveId(), request.archiveNo(),
                request.archivedAt(), request.traceId()));
        if (!registrationCompleted) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "registration visit completion sync failed");
        }
        return toVisitCaseResponse(visitCase);
    }

    @Transactional(readOnly = true)
    public VisitCaseResponse getVisitCase(CurrentUserInfo currentUser, Long visitCaseId) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseReadAccess(currentUser, visitCase);
        return toVisitCaseResponse(visitCase);
    }

    @Transactional(readOnly = true)
    public VisitCaseResponse getVisitCaseForService(Long visitCaseId) {
        return toVisitCaseResponse(requireVisitCase(visitCaseId));
    }

    @Transactional(readOnly = true)
    public ClinicalBundleResponse getClinicalBundle(Long visitCaseId, InternalActorEnvelope actor) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireClinicalBundleAccess(visitCase, actor);
        PatientSummaryResponse patientSummary = summaryFor(visitCase);
        ClinicalBundleResponse.InitialConsultationSummary initial = initialRepository.findByVisitCaseId(visitCaseId)
                .map(record -> new ClinicalBundleResponse.InitialConsultationSummary(
                        clinicalText(record.getChiefComplaint()),
                        clinicalText(record.getPresentIllness()),
                        clinicalText(record.getPhysicalExam())))
                .orElse(null);
        List<ClinicalBundleResponse.DiagnosisSummary> diagnoses = diagnosisRepository
                .findByVisitCaseIdOrderByIdAsc(visitCaseId).stream()
                .filter(diagnosis -> diagnosis.getDiagnosisName() != null)
                .map(diagnosis -> new ClinicalBundleResponse.DiagnosisSummary(
                        clinicalText(diagnosis.getDiagnosisCode()),
                        clinicalText(diagnosis.getDiagnosisName()),
                        diagnosis.isPrimaryDiagnosis()))
                .toList();
        List<ClinicalBundleResponse.MedicalOrderSummary> medicalOrders = medicalOrderRepository
                .findByVisitCaseIdOrderByIdAsc(visitCaseId).stream()
                .map(order -> new ClinicalBundleResponse.MedicalOrderSummary(
                        order.getOrderType(), order.getItemName(), order.getQuantity(), order.getInstructions()))
                .toList();
        return new ClinicalBundleResponse(visitCase.getId(), visitCase.getPatientId(),
                patientSummary == null ? null : patientSummary.patientName(), visitCase.getDoctorStaffId(),
                visitCase.getDepartmentId(), visitCase.getStatus(), initial, diagnoses, medicalOrders);
    }

    private void requireClinicalBundleAccess(VisitCase visitCase, InternalActorEnvelope actor) {
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封");
        }
        String role = actor.role().trim().toUpperCase(Locale.ROOT);
        if ("DOCTOR".equals(role)) {
            if (actor.staffId() == null || visitCase.getDoctorStaffId() == null
                    || !actor.staffId().equals(visitCase.getDoctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生只能读取本人就诊的临床数据");
            }
            return;
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetDoctorStaffId() == null || visitCase.getDoctorStaffId() == null
                    || !actor.targetDoctorStaffId().equals(visitCase.getDoctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须指定与就诊医生一致的目标医生");
            }
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "仅医生或管理员可读取就诊临床数据");
    }

    @Transactional(readOnly = true)
    public MedicalRecordHomeResponse getMedicalRecordHome(CurrentUserInfo currentUser, Long visitCaseId) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseReadAccess(currentUser, visitCase);
        PatientSummaryResponse patientSummary = summaryFor(visitCase);
        InitialConsultationResponse initial = initialRepository.findByVisitCaseId(visitCaseId)
                .map(this::toInitialResponse)
                .orElse(null);
        List<DiagnosisResponse> diagnoses = diagnosisRepository.findByVisitCaseIdOrderByIdAsc(visitCaseId).stream()
                .map(this::toDiagnosisResponse)
                .filter(diagnosis -> diagnosis.diagnosisName() != null)
                .toList();
        List<MedicalOrderResponse> orders = medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(visitCaseId).stream()
                .map(this::toMedicalOrderResponse)
                .toList();
        List<AiSuggestionDraftResponse> suggestions = aiSuggestionRepository.findByVisitCaseIdOrderByIdDesc(visitCaseId)
                .stream()
                .map(this::toAiSuggestionResponse)
                .toList();
        return new MedicalRecordHomeResponse(toVisitCaseResponse(visitCase), patientSummary, initial, diagnoses,
                orders, suggestions, toMedicalRecordHomeStatus(visitCase, initial, diagnoses, orders));
    }

    @Transactional(readOnly = true)
    public VisitCaseResponse getByRegistration(CurrentUserInfo currentUser, Long registrationId) {
        VisitCase visitCase = visitCaseRepository.findByRegistrationId(registrationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireVisitCaseReadAccess(currentUser, visitCase);
        return toVisitCaseResponse(visitCase);
    }

    @Transactional(readOnly = true)
    public List<VisitOverviewResponse> listMine(CurrentUserInfo currentUser) {
        Long patientId = requirePatientId(currentUser);
        return visitCaseRepository.findByPatientIdOrderByCreatedAtDesc(patientId).stream()
                .map(this::toOverview).toList();
    }

    @Transactional(readOnly = true)
    public List<VisitOverviewResponse> listDoctorVisits(CurrentUserInfo currentUser) {
        Long profileId = requireDoctorProfileId(currentUser);
        return visitCaseRepository.findByDoctorProfileIdOrderByCreatedAtDesc(profileId).stream()
                .map(this::toOverview).toList();
    }

    @Transactional
    public InitialConsultationResponse saveInitial(CurrentUserInfo currentUser, Long visitCaseId,
            SaveInitialConsultationRequest request) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseWriteAccess(currentUser, visitCase);
        requireVisitCaseEditable(visitCase);
        String chiefComplaint = clinicalText(request.chiefComplaint());
        if (chiefComplaint == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "chief complaint is required");
        }
        InitialConsultationRecord record = initialRepository.findByVisitCaseId(visitCaseId)
                .orElseGet(InitialConsultationRecord::new);
        record.setVisitCaseId(visitCaseId);
        record.setChiefComplaint(chiefComplaint);
        record.setPresentIllness(clinicalText(request.presentIllness()));
        record.setPhysicalExam(clinicalText(request.physicalExam()));
        initialRepository.save(record);
        return toInitialResponse(record);
    }

    @Transactional
    public DiagnosisResponse saveDiagnosis(CurrentUserInfo currentUser, Long visitCaseId,
            SaveDiagnosisRequest request) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseWriteAccess(currentUser, visitCase);
        requireVisitCaseEditable(visitCase);
        String diagnosisName = clinicalText(request.diagnosisName());
        if (diagnosisName == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "diagnosis name is required");
        }
        DiagnosisRecord record = new DiagnosisRecord();
        record.setVisitCaseId(visitCaseId);
        record.setDiagnosisCode(clinicalText(request.diagnosisCode()));
        record.setDiagnosisName(diagnosisName);
        record.setPrimaryDiagnosis(request.primaryDiagnosis());
        record.setDoctorStaffId(currentUser == null ? null : currentUser.getStaffId());
        diagnosisRepository.save(record);
        return toDiagnosisResponse(record);
    }

    @Transactional
    public AiSuggestionDraftResponse createAiSuggestionDraft(CurrentUserInfo currentUser, Long visitCaseId,
            CreateAiSuggestionDraftRequest request) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseWriteAccess(currentUser, visitCase);
        String scenario = scenarioFor(request.suggestionType());
        Map<String, Object> input = aiSuggestionInput(visitCase, request);
        var response = invokeAiSuggestion(scenario, visitCase, currentUser, input);
        if (!isSuccessfulAiSuggestion(response)) {
            throw new BusinessException(ErrorCode.AI_DEGRADED, "AI 未生成有效建议，请稍后重试");
        }
        AiSuggestionDraft draft = new AiSuggestionDraft();
        draft.setVisitCaseId(visitCaseId);
        draft.setSuggestionType(request.suggestionType());
        draft.setContentJson(writeAiSuggestionContent(response));
        draft.setSource(response.mode());
        draft.setStatus(AiSuggestionStatus.DRAFT);
        aiSuggestionRepository.save(draft);
        return toAiSuggestionResponse(draft);
    }

    private String scenarioFor(com.neusoft.cloudclinic.outpatient.domain.SuggestionType suggestionType) {
        return suggestionType == com.neusoft.cloudclinic.outpatient.domain.SuggestionType.DIAGNOSIS
                ? "DIAGNOSTIC_ASSIST" : "ORDER_SUGGESTION";
    }

    private AiSceneClient.AiSceneInvokeResponse invokeAiSuggestion(String scenario, VisitCase visitCase,
            CurrentUserInfo currentUser, Map<String, Object> input) {
        return aiSceneClient.invoke(scenario, "VISIT", String.valueOf(visitCase.getId()),
                visitCase.getPatientId(), currentUser == null ? null : currentUser.getStaffId(), input);
    }

    private boolean isSuccessfulAiSuggestion(AiSceneClient.AiSceneInvokeResponse response) {
        if (response == null) {
            return false;
        }
        String status = response.status() == null ? "" : response.status().toUpperCase(Locale.ROOT);
        if ("FAILED".equals(status)) {
            return false;
        }
        return ("SUCCEEDED".equals(status) || "SUCCESS".equals(status) || "COMPLETED".equals(status)
                || "DEGRADED".equals(status)) && response.result() != null && !response.result().isEmpty();
    }

    private Map<String, Object> aiSuggestionInput(VisitCase visitCase, CreateAiSuggestionDraftRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        Map<String, Object> doctorContext = readContentMap(request.contentJson());
        input.put("visitCase", toVisitCaseResponse(visitCase));
        input.put("initialConsultation", initialRepository.findByVisitCaseId(visitCase.getId())
                .map(this::toInitialResponse).orElse(null));
        input.put("diagnoses", diagnosisRepository.findByVisitCaseIdOrderByIdAsc(visitCase.getId()).stream()
                .map(this::toDiagnosisResponse)
                .filter(diagnosis -> diagnosis.diagnosisName() != null)
                .toList());
        input.put("medicalOrders", medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(visitCase.getId()).stream()
                .map(this::toMedicalOrderResponse)
                .toList());
        input.put("doctorProvidedContext", doctorContext.isEmpty() ? request.contentJson() : doctorContext);
        doctorContext.forEach(input::putIfAbsent);
        return input;
    }

    private Map<String, Object> readContentMap(String contentJson) {
        if (contentJson == null || contentJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(contentJson, MAP_TYPE);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            return Map.of("rawText", contentJson);
        }
    }

    private String writeAiSuggestionContent(AiSceneClient.AiSceneInvokeResponse response) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("aiRecordId", response.aiRecordId());
        content.put("aiRecordNo", response.aiRecordNo());
        content.put("status", response.status());
        content.put("mode", response.mode());
        content.put("promptVersion", response.promptVersion());
        content.put("ragHit", response.ragHit());
        content.put("result", response.result());
        content.put("warnings", response.warnings());
        try {
            return objectMapper.writeValueAsString(content);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI suggestion serialize failed");
        }
    }

    @Transactional
    public MedicalOrderResponse confirmMedicalOrder(CurrentUserInfo currentUser, Long visitCaseId,
            ConfirmMedicalOrderRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "OUTPATIENT_MEDICAL_ORDER_CONFIRM",
                "visitCase:" + visitCaseId + ":operator:" + idempotencyPrincipal(currentUser), request,
                MedicalOrderResponse.class,
                () -> confirmMedicalOrderInternal(currentUser, visitCaseId, request));
    }

    private MedicalOrderResponse confirmMedicalOrderInternal(CurrentUserInfo currentUser, Long visitCaseId,
            ConfirmMedicalOrderRequest request) {
        VisitCase visitCase = requireVisitCase(visitCaseId);
        requireVisitCaseWriteAccess(currentUser, visitCase);
        requireVisitCaseEditable(visitCase);
        validateOrderReasonableness(visitCaseId, request);
        AiSuggestionDraft acceptedDraft = null;
        if (request.aiSuggestionDraftId() != null) {
            acceptedDraft = aiSuggestionRepository.findById(request.aiSuggestionDraftId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "AI suggestion draft not found"));
            if (!Objects.equals(acceptedDraft.getVisitCaseId(), visitCaseId)
                    || acceptedDraft.getSuggestionType() != com.neusoft.cloudclinic.outpatient.domain.SuggestionType.MEDICAL_ORDER) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "medical order can only accept AI medical-order suggestions from the same visit");
            }
            acceptedDraft.setStatus(AiSuggestionStatus.ACCEPTED);
        }
        if (request.orderType() == MedicalOrderType.PRESCRIPTION) {
            // Prescriptions are created and billed by prescription-service on confirmation. Billing
            // them here produced a charge bill whose business id did not exist downstream (404).
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "处方医嘱请在处方工作台开立并确认，门诊不直接生成处方费用账单");
        }
        if (request.itemId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "medical item id is required");
        }
        CatalogServiceClient.MedicalItemSnapshot item = catalogServiceClient.getMedicalItem(request.itemId(), null);
        if (item == null || item.price() == null || !"ENABLED".equalsIgnoreCase(item.status())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "medical item is missing, disabled or unpriced");
        }
        if (!request.orderType().name().equals(item.itemType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "medical item type does not match the order type");
        }
        int quantity = request.quantity() == null || request.quantity() < 1 ? 1 : request.quantity();
        BigDecimal amount = item.price().multiply(BigDecimal.valueOf(quantity));
        if (amount.compareTo(new BigDecimal("0.01")) < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "medical item price is invalid");
        }
        MedicalOrder order = new MedicalOrder();
        order.setVisitCaseId(visitCaseId);
        order.setOrderType(request.orderType());
        order.setItemId(request.itemId());
        order.setItemName(item.name());
        order.setQuantity(quantity);
        order.setInstructions(reviewedInstructions(request, acceptedDraft));
        order.setConfirmedByStaffId(currentUser == null ? null : currentUser.getStaffId());
        medicalOrderRepository.save(order);
        Long billingBusinessId = billingBusinessId(visitCase.getId(), order.getId());
        var bill = billingServiceClient.createOrderBill(new CreateChargeBillCommand(
                billingBusinessType(order.getOrderType()), billingBusinessId, visitCase.getPatientId(),
                amount, order.getItemName(), order.getId(), visitCase.getId(),
                visitCase.getRegistrationId(), order.getItemId(), visitCase.getDoctorStaffId(),
                visitCase.getDoctorProfileId(), visitCase.getDepartmentId(), visitCase.getDepartmentName(),
                "medical-order:" + visitCase.getId() + ":" + order.getId()), UUID.randomUUID().toString());
        if (bill == null || bill.chargeBillId() == null) {
            throw new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE,
                    "charge bill creation failed, medical order was not confirmed");
        }
        order.setChargeBillId(bill.chargeBillId());
        visitCase.setStatus(VisitCaseStatus.ORDER_CONFIRMED);
        publishMedicalOrderConfirmed(visitCase, order);
        return toMedicalOrderResponse(order);
    }

    private String reviewedInstructions(ConfirmMedicalOrderRequest request, AiSuggestionDraft acceptedDraft) {
        List<String> parts = new ArrayList<>();
        if (request.instructions() != null && !request.instructions().isBlank()) {
            parts.add(request.instructions().trim());
        }
        if (request.doctorReviewConclusion() != null && !request.doctorReviewConclusion().isBlank()) {
            parts.add("医生复核：" + request.doctorReviewConclusion().trim());
        }
        if (acceptedDraft != null) {
            parts.add("AI建议草稿#" + acceptedDraft.getId() + "已由医生审核采纳后确认");
        }
        return String.join("；", parts);
    }

    private String billingBusinessType(MedicalOrderType orderType) {
        return switch (orderType) {
            case EXAMINATION -> "EXAMINATION";
            case LAB_TEST -> "LAB_TEST";
            case TREATMENT -> "TREATMENT";
            case PRESCRIPTION -> "PRESCRIPTION";
        };
    }

    private Long billingBusinessId(Long visitCaseId, Long orderId) {
        try {
            return Math.addExact(Math.multiplyExact(visitCaseId, 1_000_000L), orderId);
        } catch (ArithmeticException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "medical order billing business id overflow");
        }
    }

    private void validateOrderReasonableness(Long visitCaseId, ConfirmMedicalOrderRequest request) {
        if (request.orderType() != MedicalOrderType.EXAMINATION || !isCtExamination(request.itemName())) {
            return;
        }
        String clinicalContext = clinicalContext(visitCaseId, request.instructions());
        if (mentionsOrdinaryCold(clinicalContext) && !mentionsCtJustification(clinicalContext)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "ordinary cold visit cannot directly confirm CT examination without red-flag justification");
        }
    }

    private String clinicalContext(Long visitCaseId, String instructions) {
        List<String> parts = new ArrayList<>();
        parts.add(instructions);
        InitialConsultationRecord initial = initialRepository.findByVisitCaseId(visitCaseId).orElse(null);
        if (initial != null) {
            parts.add(initial.getChiefComplaint());
            parts.add(initial.getPresentIllness());
            parts.add(initial.getPhysicalExam());
        }
        diagnosisRepository.findByVisitCaseIdOrderByIdAsc(visitCaseId).forEach(diagnosis -> {
            parts.add(diagnosis.getDiagnosisCode());
            parts.add(diagnosis.getDiagnosisName());
        });
        return String.join(" ", parts.stream()
                .filter(text -> text != null && !text.isBlank())
                .map(String::toLowerCase)
                .toList());
    }

    private boolean isCtExamination(String itemName) {
        String text = itemName == null ? "" : itemName.toLowerCase();
        return text.contains("ct") || text.contains("计算机断层");
    }

    private boolean mentionsOrdinaryCold(String context) {
        return context.contains("普通感冒") || context.contains("感冒")
                || context.contains("上呼吸道感染") || context.contains("急性鼻咽炎");
    }

    private boolean mentionsCtJustification(String context) {
        return containsAffirmed(context, "肺炎") || containsAffirmed(context, "胸痛")
                || containsAffirmed(context, "呼吸困难") || containsAffirmed(context, "咯血")
                || containsAffirmed(context, "外伤") || containsAffirmed(context, "肿瘤")
                || containsAffirmed(context, "重症") || containsAffirmed(context, "高热")
                || containsAffirmed(context, "意识障碍") || containsAffirmed(context, "神经系统")
                || containsAffirmed(context, "红旗");
    }

    private boolean containsAffirmed(String context, String keyword) {
        int index = context.indexOf(keyword);
        while (index >= 0) {
            String prefix = context.substring(Math.max(0, index - 4), index);
            if (!prefix.contains("无") && !prefix.contains("未见") && !prefix.contains("否认")
                    && !prefix.contains("不伴") && !prefix.contains("没有")) {
                return true;
            }
            index = context.indexOf(keyword, index + keyword.length());
        }
        return false;
    }

    private VisitCaseResponse createVisitCase(ApplyRegistrationPaidEventRequest request) {
        VisitCase visitCase = new VisitCase();
        visitCase.setVisitNo("VIS" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        visitCase.setRegistrationId(request.registrationId());
        visitCase.setPatientId(request.patientId());
        visitCase.setDepartmentId(request.departmentId());
        visitCase.setDepartmentName(request.departmentName());
        visitCase.setDoctorProfileId(request.doctorProfileId());
        visitCase.setDoctorStaffId(request.doctorStaffId());
        visitCase.setDoctorName(request.doctorName());
        visitCase.setAppointmentDate(request.appointmentDate());
        visitCase.setChargeBillId(request.chargeBillId());
        visitCase.setStatus(VisitCaseStatus.WAITING);
        visitCaseRepository.save(visitCase);
        archiveReadinessClient.markRegistrationPaymentCompleted(visitCase, request);
        publishVisitCaseCreated(visitCase, request);
        return toVisitCaseResponse(visitCase);
    }

    private void publishVisitCaseCreated(VisitCase visitCase, ApplyRegistrationPaidEventRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", visitCase.getId());
        payload.put("visitNo", visitCase.getVisitNo());
        payload.put("registrationId", visitCase.getRegistrationId());
        payload.put("patientId", visitCase.getPatientId());
        payload.put("departmentId", visitCase.getDepartmentId());
        payload.put("departmentName", visitCase.getDepartmentName());
        payload.put("doctorProfileId", visitCase.getDoctorProfileId());
        payload.put("doctorStaffId", visitCase.getDoctorStaffId());
        payload.put("doctorName", visitCase.getDoctorName());
        payload.put("appointmentDate", visitCase.getAppointmentDate().toString());
        payload.put("chargeBillId", visitCase.getChargeBillId());
        payload.put("queueTicketId", request.queueTicketId());
        payload.put("paymentRecordId", request.paymentRecordId());
        payload.put("sourceEventId", request.eventId());
        payload.put("sourcePaymentEventId", request.sourcePaymentEventId());
        payload.put("status", visitCase.getStatus().name());
        outboxEventPublisher.publish("VisitCaseCreatedEvent", "VisitCase", visitCase.getId(),
                visitCase.getVersion(), "outpatient.visit-case.created.v1", payload);
    }

    private void publishMedicalOrderConfirmed(VisitCase visitCase, MedicalOrder order) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("medicalOrderId", order.getId());
        payload.put("visitCaseId", visitCase.getId());
        payload.put("patientId", visitCase.getPatientId());
        payload.put("registrationId", visitCase.getRegistrationId());
        payload.put("departmentId", visitCase.getDepartmentId());
        payload.put("doctorProfileId", visitCase.getDoctorProfileId());
        payload.put("orderType", order.getOrderType().name());
        payload.put("itemId", order.getItemId());
        payload.put("itemName", order.getItemName());
        payload.put("quantity", order.getQuantity());
        payload.put("chargeBillId", order.getChargeBillId());
        payload.put("instructions", order.getInstructions());
        outboxEventPublisher.publish("MedicalOrderConfirmedEvent", "MedicalOrder", order.getId(),
                order.getVersion(), "medical-order.confirmed.v1", payload);
    }

    private void publishVisitCaseCompleted(VisitCase visitCase, ApplyCaseArchivedEventRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("visitCaseId", visitCase.getId());
        payload.put("visitNo", visitCase.getVisitNo());
        payload.put("registrationId", visitCase.getRegistrationId());
        payload.put("patientId", visitCase.getPatientId());
        payload.put("medicalRecordId", request.medicalRecordId());
        payload.put("archiveId", request.archiveId());
        payload.put("archiveNo", request.archiveNo());
        payload.put("archivedAt", request.archivedAt() == null ? null : request.archivedAt().toString());
        payload.put("sourceEventId", request.eventId());
        payload.put("status", visitCase.getStatus().name());
        outboxEventPublisher.publish("VisitCaseCompletedEvent", "VisitCase", visitCase.getId(),
                visitCase.getVersion(), "outpatient.visit-case.completed.v1", payload);
    }

    private VisitCase requireVisitCase(Long visitCaseId) {
        return visitCaseRepository.findById(visitCaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private Long requirePatientId(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null
                || !"PATIENT".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return currentUser.getPatientId();
    }

    private String idempotencyPrincipal(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            return "anonymous";
        }
        return currentUser.getActiveRole() + ":" + currentUser.getAccountId() + ":" + currentUser.getPatientId()
                + ":" + currentUser.getStaffId() + ":" + currentUser.getProfileId() + ":"
                + currentUser.getDepartmentId();
    }

    private Long requireDoctorProfileId(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getProfileId() == null
                || !"DOCTOR".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return currentUser.getProfileId();
    }

    private void requireVisitCaseReadAccess(CurrentUserInfo currentUser, VisitCase visitCase) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("PATIENT".equals(currentUser.getActiveRole())
                && currentUser.getPatientId() != null
                && currentUser.getPatientId().equals(visitCase.getPatientId())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole())
                && currentUser.getProfileId() != null
                && currentUser.getProfileId().equals(visitCase.getDoctorProfileId())) {
            return;
        }
        if ("NURSE".equals(currentUser.getActiveRole())
                && currentUser.getDepartmentId() != null
                && currentUser.getDepartmentId().equals(visitCase.getDepartmentId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private void requireVisitCaseEditable(VisitCase visitCase) {
        if (visitCase.getStatus() == VisitCaseStatus.COMPLETED
                || visitCase.getStatus() == VisitCaseStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "visit case is " + visitCase.getStatus() + " and can no longer be modified");
        }
    }

    private void requireVisitCaseWriteAccess(CurrentUserInfo currentUser, VisitCase visitCase) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole())
                && currentUser.getProfileId() != null
                && currentUser.getProfileId().equals(visitCase.getDoctorProfileId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private VisitOverviewResponse toOverview(VisitCase visitCase) {
        PatientSummaryResponse patientSummary = summaryFor(visitCase);
        return new VisitOverviewResponse(visitCase.getId(), visitCase.getVisitNo(), visitCase.getRegistrationId(),
                visitCase.getPatientId(), patientSummary.patientName(), visitCase.getDepartmentId(), visitCase.getDepartmentName(),
                visitCase.getDoctorProfileId(), visitCase.getDoctorName(), visitCase.getAppointmentDate(),
                visitCase.getStatus(), initialRepository.findByVisitCaseId(visitCase.getId()).isPresent(),
                diagnosisRepository.findByVisitCaseIdOrderByIdAsc(visitCase.getId()).size(),
                medicalOrderRepository.findByVisitCaseIdOrderByIdAsc(visitCase.getId()).size());
    }

    private VisitCaseResponse toVisitCaseResponse(VisitCase visitCase) {
        PatientSummaryResponse patientSummary = summaryFor(visitCase);
        return new VisitCaseResponse(visitCase.getId(), visitCase.getVisitNo(), visitCase.getRegistrationId(),
                visitCase.getPatientId(), patientSummary.patientName(), visitCase.getDepartmentId(), visitCase.getDepartmentName(),
                visitCase.getDoctorProfileId(), visitCase.getDoctorStaffId(), visitCase.getDoctorName(),
                visitCase.getAppointmentDate(), visitCase.getChargeBillId(), visitCase.getStatus(),
                visitCase.getVersion());
    }

    private PatientSummaryResponse summaryFor(VisitCase visitCase) {
        PatientSummaryResponse summary = patientServiceClient.getSummary(visitCase.getId(),
                visitCase.getRegistrationId(), visitCase.getPatientId(), null);
        return summary == null ? new PatientSummaryResponse(visitCase.getPatientId(), null) : summary;
    }

    private MedicalRecordHomeStatusResponse toMedicalRecordHomeStatus(VisitCase visitCase,
            InitialConsultationResponse initial, List<DiagnosisResponse> diagnoses, List<MedicalOrderResponse> orders) {
        long unlinkedOrders = orders.stream()
                .filter(order -> order.chargeBillId() == null)
                .count();
        return new MedicalRecordHomeStatusResponse(initial != null && initial.chiefComplaint() != null,
                !diagnoses.isEmpty(), !orders.isEmpty(),
                visitCase.getStatus() == VisitCaseStatus.COMPLETED, visitCase.getChargeBillId() != null,
                !orders.isEmpty() && unlinkedOrders == 0, visitCase.getChargeBillId(), (int) unlinkedOrders);
    }

    private InitialConsultationResponse toInitialResponse(InitialConsultationRecord record) {
        return new InitialConsultationResponse(record.getId(), record.getVisitCaseId(), clinicalText(record.getChiefComplaint()),
                clinicalText(record.getPresentIllness()), clinicalText(record.getPhysicalExam()), record.getVersion());
    }

    private DiagnosisResponse toDiagnosisResponse(DiagnosisRecord record) {
        return new DiagnosisResponse(record.getId(), record.getVisitCaseId(), clinicalText(record.getDiagnosisCode()),
                clinicalText(record.getDiagnosisName()), record.isPrimaryDiagnosis(), record.getDoctorStaffId(), record.getVersion());
    }

    private String clinicalText(String value) {
        String text = value == null ? null : value.trim();
        return text == null || text.isEmpty() || isMeaninglessClinicalText(text) ? null : text;
    }

    private boolean isMeaninglessClinicalText(String value) {
        String normalized = value.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        String[] parts = normalized.split("[；;,，、]+");
        boolean hasPart = false;
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            hasPart = true;
            if (!part.equals("test") && !part.matches("persist-test-\\d+")) {
                return false;
            }
        }
        return hasPart;
    }

    private AiSuggestionDraftResponse toAiSuggestionResponse(AiSuggestionDraft draft) {
        return new AiSuggestionDraftResponse(draft.getId(), draft.getVisitCaseId(), draft.getSuggestionType(),
                draft.getContentJson(), draft.getSource(), draft.getStatus(), draft.getVersion());
    }

    private MedicalOrderResponse toMedicalOrderResponse(MedicalOrder order) {
        return new MedicalOrderResponse(order.getId(), order.getVisitCaseId(), order.getOrderType(),
                order.getItemId(), order.getItemName(), order.getQuantity(), order.getInstructions(),
                order.getConfirmedByStaffId(), order.getChargeBillId(), order.getVersion());
    }
}

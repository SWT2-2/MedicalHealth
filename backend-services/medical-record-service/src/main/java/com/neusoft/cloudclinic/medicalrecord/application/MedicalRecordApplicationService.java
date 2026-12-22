package com.neusoft.cloudclinic.medicalrecord.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.util.ContentDigestUtil;
import com.neusoft.cloudclinic.medicalrecord.domain.ArchiveIssue;
import com.neusoft.cloudclinic.medicalrecord.domain.ArchiveIssueSeverity;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchive;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveReadiness;
import com.neusoft.cloudclinic.medicalrecord.domain.CaseArchiveStatus;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordDraft;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordDraftStatus;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordStatus;
import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalGraphInput;
import com.neusoft.cloudclinic.medicalrecord.application.graph.ClinicalKnowledgeGraphService;
import com.neusoft.cloudclinic.medicalrecord.dto.AiStreamCompletedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveReadinessPreviewResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyAiFinalRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyCaseArchivedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveCaseRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveChecklistRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveIssueResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.CaseArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ClinicalGraphPreviewRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.GenerateMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordContentRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordDraftResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordIntegrityResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordDraftRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.UpdateArchiveReadinessRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicalrecord.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MedicalRecordApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MedicalRecordApplicationService.class);
    private static final TypeReference<List<ArchiveIssueResponse>> ISSUE_LIST_TYPE = new TypeReference<>() {
    };
    private static final String AI_STREAM_COMPLETED_HANDLER = "medical-record.ai-stream-completed";
    private static final String MEDICAL_RECORD_DRAFT_SCENE = "MEDICAL_RECORD_DRAFT";
    private static final java.util.Set<String> CLINICAL_GRAPH_PREVIEW_ROLES =
            java.util.Set.of("DOCTOR", "ADMIN", "ROOT");

    private final MedicalRecordDraftRepository draftRepository;
    private final MedicalRecordRepository recordRepository;
    private final CaseArchiveRepository archiveRepository;
    private final CaseArchiveReadinessRepository readinessRepository;
    private final InboxEventRepository inboxEventRepository;
    private final MedicalRecordOutboxEventPublisher outboxEventPublisher;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    private final AiSceneClient aiSceneClient;
    private final NotificationPublishClient notificationPublishClient;
    private final OutpatientServiceClient outpatientServiceClient;

    public MedicalRecordApplicationService(MedicalRecordDraftRepository draftRepository,
            MedicalRecordRepository recordRepository, CaseArchiveRepository archiveRepository,
            CaseArchiveReadinessRepository readinessRepository, InboxEventRepository inboxEventRepository,
            MedicalRecordOutboxEventPublisher outboxEventPublisher, IdempotencyService idempotencyService,
            ObjectMapper objectMapper, AiSceneClient aiSceneClient,
            NotificationPublishClient notificationPublishClient,
            OutpatientServiceClient outpatientServiceClient) {
        this.draftRepository = draftRepository;
        this.recordRepository = recordRepository;
        this.archiveRepository = archiveRepository;
        this.readinessRepository = readinessRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
        this.aiSceneClient = aiSceneClient;
        this.notificationPublishClient = notificationPublishClient;
        this.outpatientServiceClient = outpatientServiceClient;
    }

    @Transactional
    public MedicalRecordDraftResponse generateDraft(CurrentUserInfo currentUser, GenerateMedicalRecordRequest request) {
        Long doctorStaffId = requireMedicalRecordWriteAccess(currentUser, request.doctorStaffId());
        VisitCaseSnapshot visitCase = requireMatchingVisitCase(request.visitCaseId(), request.patientId(), doctorStaffId,
                request.departmentId());
        MedicalRecordDraft draft = draftRepository.findTopByVisitCaseIdOrderByIdDesc(request.visitCaseId())
                .orElseGet(MedicalRecordDraft::new);
        if (draft.getId() == null) {
            draft.setDraftNo("MRD" + UUID.randomUUID().toString().replace("-", "").substring(0, 21));
        }
        draft.setVisitCaseId(request.visitCaseId());
        draft.setPatientId(request.patientId());
        draft.setDoctorStaffId(doctorStaffId);
        draft.setDepartmentId(visitCase.departmentId());
        var aiResponse = invokeMedicalRecordAiWithFallback(request, doctorStaffId);
        draft.setAiRecordId(aiResponse.aiRecordNo() == null
                ? (aiResponse.aiRecordId() == null ? "fallback:" + request.visitCaseId() : String.valueOf(aiResponse.aiRecordId()))
                : aiResponse.aiRecordNo());
        draft.setAiStreamSessionId(request.aiStreamSessionId());
        draft.setSourceSnapshot(writeMap(aiSourceSnapshot(request, aiResponse)));
        draft.setRagHit(aiResponse.ragHit());
        draft.setAiDegraded("DEGRADED".equals(aiResponse.status()));
        draft.setStatus("DEGRADED".equals(aiResponse.status())
                ? MedicalRecordDraftStatus.AI_DEGRADED : MedicalRecordDraftStatus.READY);
        copyContent(contentFromAiResult(aiResponse.result(), request.content()), draft);
        draft.setFinalWrittenAt(LocalDateTime.now());
        draftRepository.save(draft);
        return toDraftResponse(draft);
    }

    private Map<String, Object> aiSourceSnapshot(GenerateMedicalRecordRequest request,
            AiSceneClient.AiSceneInvokeResponse aiResponse) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("requestSourceSnapshot", request.sourceSnapshot() == null ? "" : request.sourceSnapshot());
        snapshot.put("aiRecordId", aiResponse.aiRecordId() == null ? "" : aiResponse.aiRecordId());
        snapshot.put("aiRecordNo", aiResponse.aiRecordNo() == null ? "" : aiResponse.aiRecordNo());
        snapshot.put("mode", aiResponse.mode() == null ? "" : aiResponse.mode());
        snapshot.put("promptVersion", aiResponse.promptVersion() == null ? "" : aiResponse.promptVersion());
        snapshot.put("warnings", aiResponse.warnings() == null ? List.of() : aiResponse.warnings());
        snapshot.put("metadata", aiResponse.metadata() == null ? Map.of() : aiResponse.metadata());
        return snapshot;
    }

    private AiSceneClient.AiSceneInvokeResponse invokeMedicalRecordAiWithFallback(
            GenerateMedicalRecordRequest request, Long doctorStaffId) {
        try {
            return aiSceneClient.invoke(MEDICAL_RECORD_DRAFT_SCENE, "VISIT", String.valueOf(request.visitCaseId()),
                    request.patientId(), doctorStaffId, medicalRecordInput(request));
        } catch (RuntimeException ex) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("fallback", true);
            metadata.put("fallbackReason", ex.getClass().getSimpleName());
            metadata.put("fallbackMessage", ex.getMessage() == null ? "" : ex.getMessage());
            return new AiSceneClient.AiSceneInvokeResponse(null, null, MEDICAL_RECORD_DRAFT_SCENE,
                    "DEGRADED", "FALLBACK", "fallback-medical-record-v1", false,
                    contentToMap(request.content()),
                    List.of("AI病历生成暂不可用，已使用医生整理内容生成可编辑降级草稿。"), metadata);
        }
    }

    private Map<String, Object> contentToMap(MedicalRecordContentRequest content) {
        if (content == null) {
            return Map.of();
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("chiefComplaint", blankToEmpty(clinicalText(content.chiefComplaint())));
        values.put("presentIllness", blankToEmpty(clinicalText(content.presentIllness())));
        values.put("pastHistory", blankToEmpty(clinicalText(content.pastHistory())));
        values.put("physicalExam", blankToEmpty(clinicalText(content.physicalExam())));
        values.put("auxiliaryExamSummary", blankToEmpty(clinicalText(content.auxiliaryExamSummary())));
        values.put("treatmentSummary", blankToEmpty(clinicalText(content.treatmentSummary())));
        values.put("diagnosis", blankToEmpty(clinicalText(content.diagnosis())));
        values.put("treatmentAdvice", blankToEmpty(clinicalText(content.treatmentAdvice())));
        return values;
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String clinicalText(String value) {
        String text = sanitizeWorkflowHints(trim(value));
        return text == null || isMeaninglessClinicalText(text) ? null : text;
    }

    private String sanitizeWorkflowHints(String value) {
        if (value == null) {
            return null;
        }
        String text = value
                .replace("已结合当前检查/检验摘要和处置摘要，需医生复核后写入正式病历。", "建议结合当前检查/检验摘要、处置摘要和病程变化继续随访。")
                .replace("已结合当前检查/检验摘要和处置摘要，需医生复核后写入正式病历", "建议结合当前检查/检验摘要、处置摘要和病程变化继续随访")
                .replace("需医生复核后写入正式病历。", "")
                .replace("需医生复核后写入正式病历", "")
                .replace("医生复核后写入正式病历。", "")
                .replace("医生复核后写入正式病历", "")
                .trim();
        return text.isBlank() ? null : text;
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

    private Map<String, Object> medicalRecordInput(GenerateMedicalRecordRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("visitCaseId", request.visitCaseId());
        input.put("patientId", request.patientId());
        input.put("patientName", request.patientName());
        input.put("doctorStaffId", request.doctorStaffId());
        input.put("departmentId", request.departmentId());
        input.put("sourceSnapshot", request.sourceSnapshot());
        input.put("doctorProvidedContent", contentToMap(request.content()));
        return input;
    }

    @Transactional
    public MedicalRecordDraftResponse applyAiFinal(ApplyAiFinalRequest request) {
        MedicalRecordDraft draft = requireDraft(request.draftId());
        if (MedicalRecordDraftStatus.CONFIRMED.equals(draft.getStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "已确认的病历草稿不能再被 AI 终稿覆盖");
        }
        draft.setAiRecordId(request.aiRecordId() == null ? draft.getAiRecordId() : request.aiRecordId());
        draft.setRagHit(Boolean.TRUE.equals(request.ragHit()));
        draft.setAiDegraded(Boolean.TRUE.equals(request.aiDegraded()));
        draft.setStatus(Boolean.TRUE.equals(request.aiDegraded())
                ? MedicalRecordDraftStatus.AI_DEGRADED : MedicalRecordDraftStatus.READY);
        draft.setFinalWrittenAt(LocalDateTime.now());
        copyContent(request.content(), draft);
        return toDraftResponse(draft);
    }

    @Transactional
    public MedicalRecordDraftResponse saveManualDraft(CurrentUserInfo currentUser, SaveMedicalRecordDraftRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "MEDICAL_RECORD_DRAFT_SAVE",
                "visit:" + request.visitCaseId() + ":operator:" + idempotencyPrincipal(currentUser),
                new SaveDraftIdempotencyRequest(idempotencyPrincipal(currentUser), request), MedicalRecordDraftResponse.class,
                () -> doSaveManualDraft(currentUser, request));
    }

    private MedicalRecordDraftResponse doSaveManualDraft(CurrentUserInfo currentUser,
            SaveMedicalRecordDraftRequest request) {
        Long doctorStaffId = requireMedicalRecordWriteAccess(currentUser, request.doctorStaffId());
        VisitCaseSnapshot visitCase = requireMatchingVisitCase(request.visitCaseId(), request.patientId(), doctorStaffId,
                request.departmentId());
        MedicalRecordDraft draft = draftRepository.findTopByVisitCaseIdOrderByIdDesc(request.visitCaseId())
                .filter(existing -> !MedicalRecordDraftStatus.CONFIRMED.equals(existing.getStatus()))
                .orElseGet(MedicalRecordDraft::new);
        if (draft.getId() == null) {
            draft.setDraftNo("MRD" + UUID.randomUUID().toString().replace("-", "").substring(0, 21));
        }
        draft.setVisitCaseId(request.visitCaseId());
        draft.setPatientId(request.patientId());
        draft.setDoctorStaffId(doctorStaffId);
        draft.setDepartmentId(visitCase.departmentId());
        draft.setAiRecordId(null);
        draft.setAiStreamSessionId(null);
        draft.setSourceSnapshot(writeMap(Map.of("source", "DOCTOR_MANUAL_SAVE")));
        draft.setRagHit(false);
        draft.setAiDegraded(false);
        draft.setStatus(MedicalRecordDraftStatus.READY);
        copyContent(request.content(), draft);
        draft.setFinalWrittenAt(LocalDateTime.now());
        draftRepository.save(draft);
        return toDraftResponse(draft);
    }

    @Transactional(readOnly = true)
    public MedicalRecordDraftResponse currentDraft(CurrentUserInfo currentUser, Long visitCaseId) {
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId,
                "medical-record-current-draft-" + visitCaseId);
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        requireMedicalRecordWriteAccess(currentUser, visitCase.doctorStaffId());
        return draftRepository.findTopByVisitCaseIdOrderByIdDesc(visitCaseId)
                .filter(draft -> !MedicalRecordDraftStatus.CONFIRMED.equals(draft.getStatus()))
                .map(this::toDraftResponse)
                .orElse(null);
    }

    @Transactional
    public MedicalRecordDraftResponse applyAiStreamCompleted(AiStreamCompletedEventRequest request) {
        if (!"AiStreamCompletedEvent".equals(request.eventType()) || !"ai-service".equals(request.producer())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported AI stream event source");
        }
        if (!MEDICAL_RECORD_DRAFT_SCENE.equals(request.scene())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported AI stream scene");
        }
        Long visitCaseId = parseVisitCaseId(request.businessType(), request.businessId());
        // Idempotency must be decided before any remote validation: a successfully processed event
        // that is redelivered later must not start failing because the visit/doctor has changed.
        var processedInbox = inboxEventRepository.findByEventIdAndHandlerName(
                request.eventId(), AI_STREAM_COMPLETED_HANDLER);
        if (processedInbox.isPresent()) {
            // The event id alone is not enough: a caller could reuse a processed id with a different
            // visit. The stored aggregate is the originally processed businessId, so replayed events
            // must target exactly the same visit; legacy rows (aggregate = stream session) fail closed.
            String storedAggregate = processedInbox.get().getAggregateId();
            if (!java.util.Objects.equals(storedAggregate, request.businessId())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "AI stream event does not match the originally processed visit");
            }
            return draftRepository.findTopByVisitCaseIdOrderByIdDesc(visitCaseId)
                    .map(this::toDraftResponse)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        }
        Long eventPatientId = requiredPatientId(request.patientId());
        // The AI service is trusted, but the stream may have been started for an arbitrary visit by
        // a patient/client: never let it write into a visit that belongs to someone else.
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId, request.traceId());
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        if (!java.util.Objects.equals(visitCase.patientId(), eventPatientId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "AI stream does not belong to this patient");
        }
        if (request.operatorStaffId() != null && !java.util.Objects.equals(
                visitCase.doctorStaffId(), request.operatorStaffId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "AI stream does not belong to this doctor");
        }

        InboxEvent inbox = new InboxEvent();
        inbox.setEventId(request.eventId());
        inbox.setEventType(request.eventType());
        inbox.setHandlerName(AI_STREAM_COMPLETED_HANDLER);
        inbox.setSourceService(request.producer());
        // Bind the idempotency record to the visit, not the stream session, so a replay cannot be
        // redirected to another visit by keeping the original session id.
        inbox.setAggregateId(request.businessId());
        inbox.setAggregateVersion(request.aggregateVersion() == null ? 0 : request.aggregateVersion());
        inbox.setStatus(InboxStatus.PROCESSING);
        inbox.setRetryCount(0);
        inbox.setTraceId(request.traceId());
        inbox.setManualSkip(false);
        inboxEventRepository.save(inbox);

        Optional<MedicalRecordDraft> latestDraft = draftRepository.findTopByVisitCaseIdOrderByIdDesc(visitCaseId);
        if (latestDraft.isPresent() && shouldIgnoreLateAiFinal(latestDraft.get(), visitCaseId)) {
            inbox.setStatus(InboxStatus.PROCESSED);
            inbox.setProcessedAt(LocalDateTime.now());
            return toDraftResponse(latestDraft.get());
        }

        MedicalRecordDraft draft = latestDraft.orElseGet(MedicalRecordDraft::new);
        if (draft.getId() == null) {
            draft.setDraftNo("MRD" + UUID.randomUUID().toString().replace("-", "").substring(0, 21));
        }
        draft.setVisitCaseId(visitCaseId);
        draft.setPatientId(eventPatientId);
        draft.setDoctorStaffId(request.operatorStaffId());
        draft.setAiRecordId(aiRecordIdentifier(request));
        draft.setAiStreamSessionId(request.streamSessionNo());
        draft.setSourceSnapshot(writeMap(request.metadata()));
        draft.setRagHit(Boolean.TRUE.equals(request.ragHit()));
        draft.setAiDegraded(Boolean.TRUE.equals(request.aiDegraded()));
        draft.setStatus(Boolean.TRUE.equals(request.aiDegraded())
                ? MedicalRecordDraftStatus.AI_DEGRADED : MedicalRecordDraftStatus.READY);
        draft.setFinalWrittenAt(LocalDateTime.now());
        copyContent(contentFromAiFinal(request), draft);
        draftRepository.save(draft);

        inbox.setStatus(InboxStatus.PROCESSED);
        inbox.setProcessedAt(LocalDateTime.now());
        return toDraftResponse(draft);
    }

    private boolean shouldIgnoreLateAiFinal(MedicalRecordDraft draft, Long visitCaseId) {
        return MedicalRecordDraftStatus.CONFIRMED.equals(draft.getStatus())
                || recordRepository.findByVisitCaseId(visitCaseId).isPresent();
    }

    @Transactional
    public void updateArchiveReadiness(UpdateArchiveReadinessRequest request) {
        CaseArchiveReadiness readiness = readinessRepository.findByVisitCaseId(request.visitCaseId())
                .orElseGet(CaseArchiveReadiness::new);
        readiness.setVisitCaseId(request.visitCaseId());
        applyIfPresent(request.paymentCompleted(), readiness::setPaymentCompleted);
        applyIfPresent(request.refundInProgress(), readiness::setRefundInProgress);
        applyIfPresent(request.medicalTechResultCompleted(), readiness::setMedicalTechResultCompleted);
        applyIfPresent(request.treatmentCompleted(), readiness::setTreatmentCompleted);
        applyIfPresent(request.dispenseCompleted(), readiness::setDispenseCompleted);
        if (request.sourceSnapshot() != null) {
            readiness.setSourceSnapshot(writeMap(request.sourceSnapshot()));
        }
        readiness.setLastFactAt(LocalDateTime.now());
        readinessRepository.save(readiness);
    }

    @Transactional
    public MedicalRecordResponse saveConfirmed(CurrentUserInfo currentUser, SaveMedicalRecordRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "MEDICAL_RECORD_SAVE",
                "visit:" + request.visitCaseId() + ":operator:" + idempotencyPrincipal(currentUser),
                new SaveIdempotencyRequest(idempotencyPrincipal(currentUser), request), MedicalRecordResponse.class,
                () -> doSaveConfirmed(currentUser, request));
    }

    private MedicalRecordResponse doSaveConfirmed(CurrentUserInfo currentUser, SaveMedicalRecordRequest request) {
        Long doctorStaffId = requireMedicalRecordWriteAccess(currentUser, request.doctorStaffId());
        VisitCaseSnapshot visitCase = requireMatchingVisitCase(request.visitCaseId(), request.patientId(), doctorStaffId,
                request.departmentId());
        recordRepository.findByVisitCaseId(request.visitCaseId()).ifPresent(existing -> {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "medical record already confirmed");
        });
        MedicalRecordDraft draft = request.draftId() == null ? null : requireDraft(request.draftId());
        if (draft != null) {
            // A draft id is client supplied: it must belong to this exact visit/patient/doctor,
            // otherwise a doctor could confirm (and consume) another patient's draft.
            if (!java.util.Objects.equals(draft.getVisitCaseId(), request.visitCaseId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "draft does not belong to this visit case");
            }
            if (draft.getPatientId() != null && !java.util.Objects.equals(draft.getPatientId(), request.patientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "draft does not belong to this patient");
            }
            if (draft.getDoctorStaffId() != null && !java.util.Objects.equals(draft.getDoctorStaffId(), doctorStaffId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "draft belongs to another doctor");
            }
            if (MedicalRecordDraftStatus.CONFIRMED.equals(draft.getStatus())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "draft is already confirmed");
            }
        }
        MedicalRecord record = new MedicalRecord();
        record.setRecordNo("MR" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        record.setDraftId(request.draftId());
        record.setVisitCaseId(request.visitCaseId());
        record.setPatientId(request.patientId());
        record.setPatientName(trim(request.patientName()));
        record.setDoctorStaffId(doctorStaffId);
        record.setDepartmentId(visitCase.departmentId());
        record.setStatus(MedicalRecordStatus.CONFIRMED);
        record.setConfirmedByStaffId(doctorStaffId);
        record.setConfirmedAt(LocalDateTime.now());
        copyContent(request.content(), record);
        recordRepository.save(record);
        if (draft != null) {
            draft.setStatus(MedicalRecordDraftStatus.CONFIRMED);
        }
        return toRecordResponse(record);
    }

    @Transactional(readOnly = true)
    public List<MedicalRecordResponse> list(CurrentUserInfo currentUser, Long visitCaseId) {
        return list(currentUser, visitCaseId, null, null);
    }

    @Transactional(readOnly = true)
    public List<MedicalRecordResponse> list(CurrentUserInfo currentUser, Long visitCaseId, Long patientId,
            String patientKeyword) {
        if (visitCaseId != null) {
            return recordRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId).stream()
                    .peek(record -> requireRecordAccess(currentUser, record))
                    .map(this::toRecordResponse).toList();
        }
        requireRecordListAccess(currentUser, patientKeyword);
        Long effectivePatientId = effectivePatientId(currentUser, patientId, patientKeyword);
        if (effectivePatientId == null) {
            String keyword = trim(patientKeyword);
            if (keyword != null) {
                return accessibleRecordResponses(currentUser,
                        recordRepository.findByPatientNameContainingIgnoreCaseOrderByCreatedAtDesc(keyword));
            }
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "patientId or patientKeyword is required");
        }
        String keyword = trim(patientKeyword);
        if (keyword != null && !keyword.equals(String.valueOf(effectivePatientId))) {
            return accessibleRecordResponses(currentUser, recordRepository
                    .findByPatientIdAndRecordNoContainingIgnoreCaseOrderByCreatedAtDesc(effectivePatientId, keyword));
        }
        return accessibleRecordResponses(currentUser,
                recordRepository.findByPatientIdOrderByCreatedAtDesc(effectivePatientId));
    }

    @Transactional(readOnly = true)
    public MedicalRecordResponse detail(Long recordId) {
        return detail(null, recordId);
    }

    @Transactional(readOnly = true)
    public MedicalRecordResponse detail(CurrentUserInfo currentUser, Long recordId) {
        MedicalRecord record = recordRepository.findById(recordId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireRecordAccess(currentUser, record);
        return toRecordResponse(record);
    }

    /**
     * Computes the read-only MD5 integrity digest of the record's core clinical text. Access
     * control is identical to {@link #detail(CurrentUserInfo, Long)}: doctors only see their own
     * records, patients only their own, administrators all records.
     */
    @Transactional(readOnly = true)
    public MedicalRecordIntegrityResponse integrity(CurrentUserInfo currentUser, Long recordId) {
        MedicalRecord record = recordRepository.findById(recordId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireRecordAccess(currentUser, record);
        String contentDigest = ContentDigestUtil.md5Hex(coreText(record));
        return new MedicalRecordIntegrityResponse(record.getId(), ContentDigestUtil.ALGORITHM,
                contentDigest, true, Instant.now().toString());
    }

    /**
     * Deterministic read-only clinical graph for an already confirmed record. Administrators and
     * ROOT see the full quality view; the attending doctor sees the full view; a patient may only
     * read their own record and receives a rebuilt allow-listed response without internal quality
     * fields, differential data or conflict details.
     */
    @Transactional(readOnly = true)
    public MedicalRecordClinicalGraphResponse clinicalGraph(CurrentUserInfo currentUser, Long recordId) {
        MedicalRecord record = recordRepository.findById(recordId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireClinicalGraphReadAccess(currentUser, record);
        MedicalRecordClinicalGraphResponse response = ClinicalKnowledgeGraphService.analyze(
                ClinicalGraphInput.fromRecord(record));
        if (currentUser != null && "PATIENT".equals(currentUser.getActiveRole())) {
            return ClinicalKnowledgeGraphService.sanitizeForPatient(response);
        }
        return response;
    }

    /**
     * Deterministic preview for unsaved draft content. Only doctors, administrators and ROOT may
     * call it; the check does not rely on the gateway or on the legacy doctor/admin helper.
     */
    public MedicalRecordClinicalGraphResponse previewClinicalGraph(CurrentUserInfo currentUser,
            ClinicalGraphPreviewRequest request) {
        requireClinicalGraphPreviewAccess(currentUser);
        return ClinicalKnowledgeGraphService.analyze(ClinicalGraphInput.fromPreviewRequest(request));
    }

    private void requireClinicalGraphReadAccess(CurrentUserInfo currentUser, MedicalRecord record) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (isAdminOrRoot(currentUser.getActiveRole())) {
            return;
        }
        requireRecordAccess(currentUser, record);
    }

    private void requireClinicalGraphPreviewAccess(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if (!CLINICAL_GRAPH_PREVIEW_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色无权使用临床推理图谱预览");
        }
    }

    private boolean isAdminOrRoot(String role) {
        return "ADMIN".equals(role) || "ROOT".equals(role);
    }

    /**
     * Canonical text over the clinical fields. Field labels make a value moved between two fields
     * produce a different digest while keeping the representation deterministic for re-reads.
     */
    static String coreText(MedicalRecord record) {
        return String.join("\n",
                "chiefComplaint=" + nullToEmpty(record.getChiefComplaint()),
                "presentIllness=" + nullToEmpty(record.getPresentIllness()),
                "pastHistory=" + nullToEmpty(record.getPastHistory()),
                "physicalExam=" + nullToEmpty(record.getPhysicalExam()),
                "auxiliaryExamSummary=" + nullToEmpty(record.getAuxiliaryExamSummary()),
                "treatmentSummary=" + nullToEmpty(record.getTreatmentSummary()),
                "diagnosis=" + nullToEmpty(record.getDiagnosis()),
                "treatmentAdvice=" + nullToEmpty(record.getTreatmentAdvice()));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private void requireRecordAccess(CurrentUserInfo currentUser, MedicalRecord record) {
        if (canReadRecord(currentUser, record)) {
            return;
        }
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "medical record is not accessible for current user");
    }

    private List<MedicalRecordResponse> accessibleRecordResponses(CurrentUserInfo currentUser,
            List<MedicalRecord> records) {
        return records.stream()
                .filter(record -> canReadRecord(currentUser, record))
                .map(this::toRecordResponse)
                .toList();
    }

    private boolean canReadRecord(CurrentUserInfo currentUser, MedicalRecord record) {
        if (currentUser == null || currentUser.getActiveRole() == null || record == null) {
            return false;
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return true;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole())) {
            return currentUser.getStaffId() != null && currentUser.getStaffId().equals(record.getDoctorStaffId());
        }
        return "PATIENT".equals(currentUser.getActiveRole())
                && currentUser.getPatientId() != null
                && currentUser.getPatientId().equals(record.getPatientId());
    }

    @Transactional
    public CaseArchiveResponse checkArchive(CurrentUserInfo currentUser, Long visitCaseId,
            ArchiveChecklistRequest checklist) {
        requireDoctorOrAdmin(currentUser);
        requireArchiveVisitAccess(currentUser, visitCaseId);
        return doCheckArchive(visitCaseId, checklist);
    }

    private CaseArchiveResponse doCheckArchive(Long visitCaseId, ArchiveChecklistRequest checklist) {
        CaseArchive archive = archiveRepository.findByVisitCaseId(visitCaseId).orElseGet(CaseArchive::new);
        if (archive.getStatus() == CaseArchiveStatus.ARCHIVED) {
            return toArchiveResponse(archive);
        }
        MedicalRecord record = recordRepository.findByVisitCaseId(visitCaseId).orElse(null);
        if (record != null && record.getStatus() == MedicalRecordStatus.ARCHIVED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "病历与归档状态不一致，请核实");
        }
        CaseArchiveReadiness readiness = readinessRepository.findByVisitCaseId(visitCaseId).orElse(null);
        List<ArchiveIssueResponse> blocking = blockingIssues(record, readiness, checklist);
        List<ArchiveIssueResponse> warnings = warningIssues(checklist, record, visitCaseId);
        if (archive.getId() == null) {
            archive.setArchiveNo("CA" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        }
        archive.setVisitCaseId(visitCaseId);
        archive.setMedicalRecordId(record == null ? null : record.getId());
        archive.setPatientId(record == null ? 0L : record.getPatientId());
        archive.setDoctorStaffId(record == null ? null : record.getDoctorStaffId());
        archive.setStatus(CaseArchiveStatus.CHECKED);
        archive.setBlockingJson(writeIssues(blocking));
        archive.setWarningJson(writeIssues(warnings));
        archiveRepository.save(archive);
        return toArchiveResponse(archive);
    }

    @Transactional
    public CaseArchiveResponse archive(CurrentUserInfo currentUser, ArchiveCaseRequest request, String idempotencyKey) {
        requireDoctorOrAdmin(currentUser);
        requireArchiveVisitAccess(currentUser, request.visitCaseId());
        return idempotencyService.execute(idempotencyKey, "CASE_ARCHIVE",
                "visit:" + request.visitCaseId() + ":operator:" + idempotencyPrincipal(currentUser),
                new ArchiveIdempotencyRequest(idempotencyPrincipal(currentUser), request), CaseArchiveResponse.class,
                () -> doArchive(currentUser, doCheckArchive(request.visitCaseId(), request.checklist())));
    }

    @Transactional(readOnly = true)
    public ArchiveReadinessPreviewResponse archiveStatus(CurrentUserInfo currentUser, Long visitCaseId) {
        requireDoctorOrAdmin(currentUser);
        requireArchiveVisitAccess(currentUser, visitCaseId);
        return readArchiveReadiness(visitCaseId, currentUser);
    }

    @Transactional(readOnly = true)
    public ArchiveReadinessPreviewResponse previewArchiveReadiness(InternalActorEnvelope actor, Long visitCaseId) {
        if (visitCaseId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        VisitCaseSnapshot visitCase = requireAiVisitCase(actor, visitCaseId);
        Long doctorStaffId = requireAiVisitCaseAccess(actor, visitCase);
        return readArchiveReadiness(visitCaseId, aiDoctor(actor, doctorStaffId, visitCase.departmentId()));
    }

    private ArchiveReadinessPreviewResponse readArchiveReadiness(Long visitCaseId, CurrentUserInfo currentUser) {
        MedicalRecord record = recordRepository.findByVisitCaseId(visitCaseId).orElse(null);
        if (record != null) {
            requireRecordAccess(currentUser, record);
        }
        CaseArchiveReadiness readiness = readinessRepository.findByVisitCaseId(visitCaseId).orElse(null);
        CaseArchive archive = archiveRepository.findByVisitCaseId(visitCaseId).orElse(null);
        boolean archived = archive != null && archive.getStatus() == CaseArchiveStatus.ARCHIVED;
        return new ArchiveReadinessPreviewResponse(visitCaseId,
                record != null,
                record == null ? null : record.getId(),
                record == null ? null : record.getRecordNo(),
                record == null ? null : record.getStatus().name(),
                archive == null ? null : archive.getStatus(),
                archive == null ? null : archive.getId(),
                archive == null ? null : archive.getArchiveNo(),
                archived ? readIssues(archive.getBlockingJson()) : externalBlockingIssues(readiness, null),
                archived ? readIssues(archive.getWarningJson()) : warningIssues(null, record, visitCaseId),
                record == null ? null : record.getVersion());
    }

    @Transactional
    public AiSaveAndArchiveResponse saveAndArchiveForAi(InternalActorEnvelope actor,
            AiSaveAndArchiveRequest request, String idempotencyKey) {
        if (request == null || request.visitCaseId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        VisitCaseSnapshot visitCase = requireAiVisitCase(actor, request.visitCaseId());
        Long doctorStaffId = requireAiVisitCaseAccess(actor, visitCase);
        CurrentUserInfo doctor = aiDoctor(actor, doctorStaffId, visitCase.departmentId());
        if (!request.isOperationValid()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "病历操作类型与正文或预期记录不匹配");
        }
        if (request.operation() == null) {
            // Legacy callers resume by visit and use separate :save and :archive keys.
            return doSaveAndArchiveForAi(doctor, visitCase, request, idempotencyKey);
        }
        // Replay the whole result before checking the version changed by this very operation.
        return idempotencyService.execute(idempotencyKey, "AI_MEDICAL_RECORD_SAVE_AND_ARCHIVE",
                "visit:" + visitCase.id() + ":operator:" + idempotencyPrincipal(doctor),
                new AiArchiveIdempotencyRequest(actor, visitCase.patientId(), request), AiSaveAndArchiveResponse.class,
                () -> doSaveAndArchiveForAi(doctor, visitCase, request, idempotencyKey));
    }

    private AiSaveAndArchiveResponse doSaveAndArchiveForAi(CurrentUserInfo doctor, VisitCaseSnapshot visitCase,
            AiSaveAndArchiveRequest request, String idempotencyKey) {
        boolean legacy = request.operation() == null;
        MedicalRecord record = recordRepository.findByVisitCaseId(request.visitCaseId()).orElse(null);
        if (record != null) {
            requireRecordBelongsToVisitAndDoctor(record, visitCase, doctor.getStaffId());
        }
        if (AiSaveAndArchiveRequest.CREATE_AND_ARCHIVE.equals(request.operation()) && record != null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "已有正式病历，请重新读取并复核");
        }
        if (AiSaveAndArchiveRequest.ARCHIVE_EXISTING.equals(request.operation())
                && (record == null || request.expectedRecordId() == null || request.expectedVersion() == null
                || !request.expectedRecordId().equals(record.getId())
                || !request.expectedVersion().equals(record.getVersion()))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "病历标识或版本缺失或已改变，请重新读取并复核");
        }
        boolean savedNow = record == null;
        if (savedNow) {
            SaveMedicalRecordRequest save = new SaveMedicalRecordRequest(null, visitCase.id(), visitCase.patientId(),
                    visitCase.patientName(), doctor.getStaffId(), visitCase.departmentId(), request.content());
            if (legacy) {
                saveConfirmed(doctor, save, idempotencyKey == null ? null : idempotencyKey + ":save");
            } else {
                doSaveConfirmed(doctor, save);
            }
            recordRepository.flush();
            record = requireRecordByVisit(visitCase.id());
        }
        CaseArchiveResponse result = doCheckArchive(visitCase.id(), null);
        if (result.status() == CaseArchiveStatus.ARCHIVED && (record.getStatus() != MedicalRecordStatus.ARCHIVED
                || (result.medicalRecordId() != null && !result.medicalRecordId().equals(record.getId())))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "病历与归档状态不一致，请核实");
        }
        if (result.status() != CaseArchiveStatus.ARCHIVED && result.blocking().isEmpty()) {
            result = legacy ? archive(doctor, new ArchiveCaseRequest(visitCase.id(), null),
                    idempotencyKey == null ? null : idempotencyKey + ":archive") : doArchive(doctor, result);
        }
        String status = result.status() == CaseArchiveStatus.ARCHIVED
                ? AiSaveAndArchiveResponse.STATUS_ARCHIVED : AiSaveAndArchiveResponse.STATUS_SAVED_PENDING_ARCHIVE;
        return new AiSaveAndArchiveResponse(status, visitCase.id(), record.getId(), record.getRecordNo(),
                result.id(), result.archiveNo(), result.blocking(), result.warnings(), savedNow, record.getVersion());
    }

    private VisitCaseSnapshot requireAiVisitCase(InternalActorEnvelope actor, Long visitCaseId) {
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封（X-Actor-*）");
        }
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId,
                "medical-record-ai-visit-" + visitCaseId);
        if (visitCase == null || !visitCaseId.equals(visitCase.id())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        return visitCase;
    }

    private Long requireAiVisitCaseAccess(InternalActorEnvelope actor, VisitCaseSnapshot visitCase) {
        if (actor.targetPatientId() != null && !actor.targetPatientId().equals(visitCase.patientId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "患者与就诊记录不匹配");
        }
        String role = actor.role().trim().toUpperCase(Locale.ROOT);
        if ("PATIENT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "患者无权访问病历助手内部接口");
        }
        if ("DOCTOR".equals(role)) {
            if (actor.staffId() == null
                    || !java.util.Objects.equals(visitCase.doctorStaffId(), actor.staffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生只能操作本人接诊的病历");
            }
            return actor.staffId();
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetDoctorStaffId() == null
                    || !java.util.Objects.equals(visitCase.doctorStaffId(), actor.targetDoctorStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须显式指定接诊医生（targetDoctorStaffId）");
            }
            return actor.targetDoctorStaffId();
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色不允许操作病历助手内部接口");
    }

    private void requireRecordBelongsToVisitAndDoctor(MedicalRecord record, VisitCaseSnapshot visitCase,
            Long doctorStaffId) {
        if (!visitCase.id().equals(record.getVisitCaseId())
                || !java.util.Objects.equals(record.getPatientId(), visitCase.patientId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "medical record belongs to another patient");
        }
        if (!doctorStaffId.equals(record.getDoctorStaffId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "medical record belongs to another doctor");
        }
    }

    private CurrentUserInfo aiDoctor(InternalActorEnvelope actor, Long doctorStaffId, Long departmentId) {
        return new CurrentUserInfo(actor == null ? null : actor.accountId(), "DOCTOR",
                java.util.Set.of("DOCTOR"), null, doctorStaffId, departmentId, null,
                actor == null ? null : actor.tenantId(), 0L, 0L);
    }

    private CaseArchiveResponse doArchive(CurrentUserInfo currentUser, CaseArchiveResponse checked) {
        if (checked.status() == CaseArchiveStatus.ARCHIVED) {
            return checked;
        }
        if (!checked.blocking().isEmpty()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "case archive has blocking issues");
        }
        CaseArchive archive = archiveRepository.findByVisitCaseId(checked.visitCaseId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        MedicalRecord record = requireRecordByVisit(checked.visitCaseId());
        requireMedicalRecordWriteAccess(currentUser, record.getDoctorStaffId());
        archive.setStatus(CaseArchiveStatus.ARCHIVED);
        archive.setArchivedByStaffId(currentUser == null ? record.getDoctorStaffId() : currentUser.getStaffId());
        archive.setArchivedAt(LocalDateTime.now());
        record.setStatus(MedicalRecordStatus.ARCHIVED);
        // Resolve optimistic-lock conflicts before publishing events or notifying other services.
        recordRepository.flush();
        publishCaseArchived(archive, record);
        if (!syncVisitCaseArchived(archive, record)) {
            archive.setWarningJson(writeIssues(appendWarning(readIssues(archive.getWarningJson()),
                    "OUTPATIENT_SYNC_FAILED", "门诊就诊状态同步失败")));
        }
        if (!publishCaseArchivedNotification(archive, record)) {
            archive.setWarningJson(writeIssues(appendWarning(readIssues(archive.getWarningJson()),
                    "NOTIFICATION_FAILED", "通知投递失败")));
        }
        return toArchiveResponse(archive);
    }

    private List<ArchiveIssueResponse> blockingIssues(MedicalRecord record, CaseArchiveReadiness readiness,
            ArchiveChecklistRequest checklist) {
        List<ArchiveIssueResponse> blocking = new ArrayList<>(externalBlockingIssues(readiness, checklist));
        if (record == null) {
            blocking.add(issue(ArchiveIssueSeverity.BLOCKING, "MEDICAL_RECORD_NOT_CONFIRMED", "病历未确认"));
        }
        return List.copyOf(blocking);
    }

    /**
     * External facts that block archiving independently of the medical record itself (unpaid fees,
     * refunds in progress, unfinished results and undispensed prescriptions).
     */
    private List<ArchiveIssueResponse> externalBlockingIssues(CaseArchiveReadiness readiness,
            ArchiveChecklistRequest checklist) {
        boolean paid = requiredArchiveFact(readiness == null ? null : readiness.getPaymentCompleted(),
                checklist == null || checklist.paymentCompleted(), "paymentCompleted");
        boolean refunding = blockingArchiveFact(readiness == null ? null : readiness.getRefundInProgress(),
                checklist != null && checklist.refundInProgress());
        boolean resultDone = optionalArchiveFact(readiness == null ? null : readiness.getMedicalTechResultCompleted(),
                checklist == null || checklist.medicalTechResultCompleted(), "medicalTechResultCompleted")
                && optionalArchiveFact(readiness == null ? null : readiness.getTreatmentCompleted(),
                checklist == null || checklist.treatmentCompleted(), "treatmentCompleted");
        boolean dispensed = optionalArchiveFact(readiness == null ? null : readiness.getDispenseCompleted(),
                checklist == null || checklist.dispenseCompleted(), "dispenseCompleted");
        return java.util.stream.Stream.of(
                !paid ? issue(ArchiveIssueSeverity.BLOCKING, "UNPAID", "未支付费用") : null,
                refunding ? issue(ArchiveIssueSeverity.BLOCKING, "REFUND_IN_PROGRESS", "存在退款中费用") : null,
                !resultDone ? issue(ArchiveIssueSeverity.BLOCKING, "RESULT_NOT_COMPLETED", "检查/检验/处置结果未完成") : null,
                !dispensed ? issue(ArchiveIssueSeverity.BLOCKING, "DISPENSE_NOT_COMPLETED", "处方未发药") : null)
                .filter(java.util.Objects::nonNull).toList();
    }

    private boolean requiredArchiveFact(Boolean readinessFact, boolean checklistValue, String factName) {
        if (readinessFact != null) {
            return readinessFact;
        }
        log.warn("Archive readiness fact {} missing; rejecting archive until authoritative fact arrives", factName);
        return false;
    }

    private boolean optionalArchiveFact(Boolean readinessFact, boolean checklistValue, String factName) {
        if (readinessFact != null) {
            return readinessFact;
        }
        if (!checklistValue) {
            return false;
        }
        log.info("Archive readiness fact {} missing; treating as not applicable", factName);
        return true;
    }

    private boolean blockingArchiveFact(Boolean readinessFact, boolean checklistValue) {
        return readinessFact != null ? readinessFact : checklistValue;
    }

    private List<ArchiveIssueResponse> warningIssues(ArchiveChecklistRequest checklist, MedicalRecord record,
            Long visitCaseId) {
        List<ArchiveIssueResponse> warnings = new ArrayList<>();
        if (checklist != null && checklist.notificationFailed()) {
            warnings = appendWarning(warnings, "NOTIFICATION_FAILED", "通知投递失败");
        }
        MedicalRecordDraft draft = archiveDraft(record, visitCaseId);
        boolean aiDegraded = (checklist != null && checklist.aiDegraded())
                || (draft != null && Boolean.TRUE.equals(draft.getAiDegraded()));
        boolean ragMissed = (checklist != null && checklist.ragMissed())
                || (draft != null && Boolean.FALSE.equals(draft.getRagHit()));
        if (aiDegraded) {
            warnings = appendWarning(warnings, "AI_DEGRADED", "AI 已降级");
        }
        if (ragMissed) {
            warnings = appendWarning(warnings, "RAG_MISSED", "RAG 未命中");
        }
        return warnings;
    }

    private MedicalRecordDraft archiveDraft(MedicalRecord record, Long visitCaseId) {
        if (record != null && record.getDraftId() != null) {
            return draftRepository.findById(record.getDraftId()).orElse(null);
        }
        return draftRepository.findTopByVisitCaseIdOrderByIdDesc(visitCaseId).orElse(null);
    }

    private List<ArchiveIssueResponse> appendWarning(List<ArchiveIssueResponse> warnings, String code,
            String message) {
        if (warnings.stream().anyMatch(issue -> code.equals(issue.code()))) {
            return warnings;
        }
        List<ArchiveIssueResponse> next = new ArrayList<>(warnings);
        next.add(issue(ArchiveIssueSeverity.WARNING, code, message));
        return next;
    }

    private ArchiveIssueResponse issue(ArchiveIssueSeverity severity, String code, String message) {
        ArchiveIssue issue = new ArchiveIssue(severity, code, message);
        return new ArchiveIssueResponse(issue.severity(), issue.code(), issue.message());
    }

    private void applyIfPresent(Boolean value, java.util.function.Consumer<Boolean> setter) {
        if (value != null) {
            setter.accept(value);
        }
    }

    private MedicalRecordDraft requireDraft(Long draftId) {
        return draftRepository.findById(draftId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private MedicalRecord requireRecordByVisit(Long visitCaseId) {
        return recordRepository.findByVisitCaseId(visitCaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT, "medical record not confirmed"));
    }

    private Long parseVisitCaseId(String businessType, String businessId) {
        if (!"VISIT".equals(businessType) || businessId == null || businessId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "AI stream event must target VISIT business");
        }
        try {
            return Long.valueOf(businessId.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "AI stream VISIT businessId must be numeric");
        }
    }

    private Long requiredPatientId(Long patientId) {
        if (patientId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "patientId is required");
        }
        return patientId;
    }

    private Long effectivePatientId(CurrentUserInfo currentUser, Long patientId, String patientKeyword) {
        Long tokenPatientId = currentUser == null ? null : currentUser.getPatientId();
        if (tokenPatientId != null) {
            if (patientId != null && !tokenPatientId.equals(patientId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient can only query own medical records");
            }
            Long keywordPatientId = numericKeyword(patientKeyword);
            if (keywordPatientId != null && !tokenPatientId.equals(keywordPatientId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "patient can only query own medical records");
            }
            return tokenPatientId;
        }
        if (patientId != null) {
            return patientId;
        }
        return numericKeyword(patientKeyword);
    }

    private void requireRecordListAccess(CurrentUserInfo currentUser, String patientKeyword) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole()) || "DOCTOR".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("PATIENT".equals(currentUser.getActiveRole()) && currentUser.getPatientId() != null) {
            String keyword = trim(patientKeyword);
            if (keyword == null || keyword.chars().allMatch(Character::isDigit)) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors can query patient medical record histories");
    }

    private Long requireMedicalRecordWriteAccess(CurrentUserInfo currentUser, Long requestedDoctorStaffId) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return requestedDoctorStaffId;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getStaffId() != null) {
            if (requestedDoctorStaffId != null && !currentUser.getStaffId().equals(requestedDoctorStaffId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "doctor can only confirm own medical records");
            }
            return currentUser.getStaffId();
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors can maintain medical records");
    }

    private VisitCaseSnapshot requireMatchingVisitCase(Long visitCaseId, Long patientId, Long doctorStaffId,
            Long departmentId) {
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId,
                "medical-record-validate-visit-" + visitCaseId);
        if (visitCase == null || visitCase.id() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        if (!java.util.Objects.equals(visitCase.patientId(), patientId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "medical record patient does not match visit case");
        }
        if (doctorStaffId != null && !java.util.Objects.equals(visitCase.doctorStaffId(), doctorStaffId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "medical record doctor does not match visit case");
        }
        if (departmentId != null && !java.util.Objects.equals(visitCase.departmentId(), departmentId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "medical record department does not match visit case");
        }
        return visitCase;
    }

    private void requireDoctorOrAdmin(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (!"DOCTOR".equals(currentUser.getActiveRole()) && !"ADMIN".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors can archive cases");
        }
    }

    private void requireArchiveVisitAccess(CurrentUserInfo currentUser, Long visitCaseId) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(visitCaseId,
                "medical-record-archive-access-" + visitCaseId);
        if (visitCase == null || !visitCaseId.equals(visitCase.id())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
        }
        if (currentUser.getStaffId() == null || !currentUser.getStaffId().equals(visitCase.doctorStaffId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "doctor can only check own visit archives");
        }
    }

    private Long numericKeyword(String keyword) {
        String text = trim(keyword);
        if (text == null || !text.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "patientKeyword is too large");
        }
    }

    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    private String aiRecordIdentifier(AiStreamCompletedEventRequest request) {
        if (request.aiRecordNo() != null && !request.aiRecordNo().isBlank()) {
            return request.aiRecordNo();
        }
        return request.aiRecordId() == null ? null : String.valueOf(request.aiRecordId());
    }

    private MedicalRecordContentRequest contentFromAiFinal(AiStreamCompletedEventRequest request) {
        Map<String, Object> result = request.finalResult() == null ? Map.of() : request.finalResult();
        return new MedicalRecordContentRequest(
                stringValue(result, "chiefComplaint", request.finalText()),
                stringValue(result, "presentIllness", request.finalText()),
                stringValue(result, "pastHistory", null),
                stringValue(result, "physicalExam", null),
                stringValueAny(result, null, "auxiliaryExamSummary", "examSummary", "labSummary", "examAndLabSummary"),
                stringValue(result, "treatmentSummary", null),
                stringValue(result, "diagnosis", null),
                stringValueAny(result, null, "treatmentAdvice", "treatmentPlan", "doctorAdvice", "medicalAdvice"));
    }

    private MedicalRecordContentRequest contentFromAiResult(Map<String, Object> result,
            MedicalRecordContentRequest fallback) {
        Map<String, Object> values = result == null ? Map.of() : result;
        return new MedicalRecordContentRequest(
                stringValue(values, "chiefComplaint", fallback == null ? null : fallback.chiefComplaint()),
                stringValue(values, "presentIllness", fallback == null ? null : fallback.presentIllness()),
                stringValue(values, "pastHistory", fallback == null ? null : fallback.pastHistory()),
                stringValue(values, "physicalExam", fallback == null ? null : fallback.physicalExam()),
                stringValueAny(values, fallback == null ? null : fallback.auxiliaryExamSummary(),
                        "auxiliaryExamSummary", "examSummary", "labSummary", "examAndLabSummary"),
                stringValue(values, "treatmentSummary", fallback == null ? null : fallback.treatmentSummary()),
                stringValue(values, "diagnosis", fallback == null ? null : fallback.diagnosis()),
                stringValueAny(values, fallback == null ? null : fallback.treatmentAdvice(),
                        "treatmentAdvice", "treatmentPlan", "doctorAdvice", "medicalAdvice"));
    }

    private String stringValueAny(Map<String, Object> values, String fallback, String... keys) {
        for (String key : keys) {
            String value = stringValue(values, key, null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return fallback;
    }

    private String stringValue(Map<String, Object> values, String key, String fallback) {
        Object value = values.get(key);
        if (value == null) {
            return clinicalText(fallback);
        }
        String text = value.toString();
        String cleaned = clinicalText(text);
        return cleaned == null ? clinicalText(fallback) : cleaned;
    }

    private String writeMap(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI stream metadata serialize failed");
        }
    }

    private Long staffId(CurrentUserInfo currentUser, Long fallback) {
        return currentUser == null || currentUser.getStaffId() == null ? fallback : currentUser.getStaffId();
    }

    private String idempotencyPrincipal(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            return "anonymous";
        }
        if (currentUser.getAccountId() != null) {
            return "account:" + currentUser.getAccountId();
        }
        if (currentUser.getStaffId() != null) {
            return "staff:" + currentUser.getStaffId();
        }
        if (currentUser.getPatientId() != null) {
            return "patient:" + currentUser.getPatientId();
        }
        return "anonymous";
    }

    private void copyContent(MedicalRecordContentRequest content, MedicalRecordDraft target) {
        if (content == null) {
            return;
        }
        target.setChiefComplaint(clinicalText(content.chiefComplaint()));
        target.setPresentIllness(clinicalText(content.presentIllness()));
        target.setPastHistory(clinicalText(content.pastHistory()));
        target.setPhysicalExam(clinicalText(content.physicalExam()));
        target.setAuxiliaryExamSummary(clinicalText(content.auxiliaryExamSummary()));
        target.setTreatmentSummary(clinicalText(content.treatmentSummary()));
        target.setDiagnosis(clinicalText(content.diagnosis()));
        target.setTreatmentAdvice(clinicalText(content.treatmentAdvice()));
    }

    private void copyContent(MedicalRecordContentRequest content, MedicalRecord target) {
        if (content == null) {
            return;
        }
        target.setChiefComplaint(clinicalText(content.chiefComplaint()));
        target.setPresentIllness(clinicalText(content.presentIllness()));
        target.setPastHistory(clinicalText(content.pastHistory()));
        target.setPhysicalExam(clinicalText(content.physicalExam()));
        target.setAuxiliaryExamSummary(clinicalText(content.auxiliaryExamSummary()));
        target.setTreatmentSummary(clinicalText(content.treatmentSummary()));
        target.setDiagnosis(clinicalText(content.diagnosis()));
        target.setTreatmentAdvice(clinicalText(content.treatmentAdvice()));
    }

    private void publishCaseArchived(CaseArchive archive, MedicalRecord record) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("archiveId", archive.getId());
        payload.put("archiveNo", archive.getArchiveNo());
        payload.put("visitCaseId", archive.getVisitCaseId());
        payload.put("medicalRecordId", record.getId());
        payload.put("patientId", record.getPatientId());
        payload.put("doctorStaffId", record.getDoctorStaffId());
        payload.put("archivedAt", archive.getArchivedAt().toString());
        payload.put("warnings", readIssues(archive.getWarningJson()));
        outboxEventPublisher.publish("CaseArchivedEvent", "CaseArchive", archive.getId(),
                archive.getVersion(), "medical-record.case.archived.v1", payload);
    }

    private boolean syncVisitCaseArchived(CaseArchive archive, MedicalRecord record) {
        String traceId = "case-archived:" + archive.getId();
        return outpatientServiceClient.applyCaseArchived(new ApplyCaseArchivedEventRequest(
                archive.getVisitCaseId(), record.getId(), archive.getId(), archive.getArchiveNo(),
                archive.getArchivedAt(), traceId, traceId));
    }

    private boolean publishCaseArchivedNotification(CaseArchive archive, MedicalRecord record) {
        String sourceEventId = "case-archived:" + archive.getId();
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    sourceEventId,
                    "CaseArchivedEvent",
                    null,
                    null,
                    "medical-record-service",
                    "CASE_ARCHIVED",
                    null,
                    record.getPatientId(),
                    null,
                    "PATIENT",
                    record.getDepartmentId(),
                    archive.getVisitCaseId(),
                    "电子病历已归档",
                    "病历 " + record.getRecordNo() + " 已正式归档，可在患者端查看。",
                    "INFO",
                    "CASE_ARCHIVE",
                    String.valueOf(archive.getId()),
                    "case-archived:" + archive.getId()), sourceEventId,
                    "notification:case-archived:" + archive.getId());
            return true;
        } catch (RuntimeException ex) {
            log.warn("Failed to publish case archive notification archiveId={}", archive.getId(), ex);
            return false;
        }
    }

    private String writeIssues(List<ArchiveIssueResponse> issues) {
        try {
            return objectMapper.writeValueAsString(issues);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "archive issues serialize failed");
        }
    }

    private List<ArchiveIssueResponse> readIssues(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, ISSUE_LIST_TYPE);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "archive issues parse failed");
        }
    }

    private MedicalRecordDraftResponse toDraftResponse(MedicalRecordDraft draft) {
        return new MedicalRecordDraftResponse(draft.getId(), draft.getDraftNo(), draft.getVisitCaseId(),
                draft.getPatientId(), draft.getDoctorStaffId(), draft.getDepartmentId(), draft.getAiRecordId(),
                draft.getAiStreamSessionId(), draft.getStatus(), clinicalText(draft.getChiefComplaint()), clinicalText(draft.getPresentIllness()),
                clinicalText(draft.getPastHistory()), clinicalText(draft.getPhysicalExam()), clinicalText(draft.getAuxiliaryExamSummary()),
                clinicalText(draft.getTreatmentSummary()), clinicalText(draft.getDiagnosis()), clinicalText(draft.getTreatmentAdvice()), draft.getRagHit(),
                draft.getAiDegraded(), draft.getFinalWrittenAt(), draft.getVersion());
    }

    private MedicalRecordResponse toRecordResponse(MedicalRecord record) {
        return new MedicalRecordResponse(record.getId(), record.getRecordNo(), record.getDraftId(),
                record.getVisitCaseId(), record.getPatientId(), record.getPatientName(), record.getDoctorStaffId(),
                record.getDepartmentId(), record.getStatus(), clinicalText(record.getChiefComplaint()), clinicalText(record.getPresentIllness()),
                clinicalText(record.getPastHistory()), clinicalText(record.getPhysicalExam()), clinicalText(record.getAuxiliaryExamSummary()),
                clinicalText(record.getTreatmentSummary()), clinicalText(record.getDiagnosis()), clinicalText(record.getTreatmentAdvice()), record.getConfirmedByStaffId(),
                record.getConfirmedAt(), record.getVersion());
    }

    private CaseArchiveResponse toArchiveResponse(CaseArchive archive) {
        return new CaseArchiveResponse(archive.getId(), archive.getArchiveNo(), archive.getVisitCaseId(),
                archive.getMedicalRecordId(), archive.getPatientId(), archive.getDoctorStaffId(), archive.getStatus(),
                readIssues(archive.getBlockingJson()), readIssues(archive.getWarningJson()),
                archive.getArchivedByStaffId(), archive.getArchivedAt(), archive.getVersion());
    }

    private record SaveIdempotencyRequest(String operator, SaveMedicalRecordRequest request) {
    }

    private record SaveDraftIdempotencyRequest(String operator, SaveMedicalRecordDraftRequest request) {
    }

    private record ArchiveIdempotencyRequest(String operator, ArchiveCaseRequest request) {
    }

    private record AiArchiveIdempotencyRequest(InternalActorEnvelope actor, Long patientId, AiSaveAndArchiveRequest request) {
    }
}

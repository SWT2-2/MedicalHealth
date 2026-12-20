package com.neusoft.cloudclinic.medicaltech.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.medicaltech.domain.AiPreliminaryReport;
import com.neusoft.cloudclinic.medicaltech.domain.AiReportStatus;
import com.neusoft.cloudclinic.medicaltech.domain.FinalResult;
import com.neusoft.cloudclinic.medicaltech.domain.ImageAiAnalysisRecord;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTask;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskStatus;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.AiPreliminaryReportResponse;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateAiPreliminaryReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateFinalResultRequest;
import com.neusoft.cloudclinic.medicaltech.dto.FinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.dto.ImageAiAnalysisResponse;
import com.neusoft.cloudclinic.medicaltech.dto.MedicalTechTaskResponse;
import com.neusoft.cloudclinic.medicaltech.dto.RequestAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiAnalysisRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.VisitFinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneInvokeResponse;
import com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.medicaltech.repository.AiPreliminaryReportRepository;
import com.neusoft.cloudclinic.medicaltech.repository.FinalResultRepository;
import com.neusoft.cloudclinic.medicaltech.repository.ImageAiAnalysisRecordRepository;
import com.neusoft.cloudclinic.medicaltech.repository.MedicalTechTaskRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MedicalTechApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MedicalTechApplicationService.class);
    private static final Set<MedicalTechTaskStatus> ARCHIVE_TERMINAL_STATUSES = Set.of(
            MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED,
            MedicalTechTaskStatus.CANCELLED,
            MedicalTechTaskStatus.MANUAL_CLOSED);

    private final MedicalTechTaskRepository taskRepository;
    private final AiPreliminaryReportRepository aiReportRepository;
    private final FinalResultRepository finalResultRepository;
    private final ImageAiAnalysisRecordRepository imageAnalysisRepository;
    private final InboxEventRepository inboxEventRepository;
    private final MedicalTechOutboxEventPublisher outboxEventPublisher;
    private final AiSceneClient aiSceneClient;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;
    private final PatientServiceClient patientServiceClient;
    private final ObjectMapper objectMapper;
    private final NotificationPublishClient notificationPublishClient;

    public MedicalTechApplicationService(MedicalTechTaskRepository taskRepository,
            AiPreliminaryReportRepository aiReportRepository, FinalResultRepository finalResultRepository,
            ImageAiAnalysisRecordRepository imageAnalysisRepository, InboxEventRepository inboxEventRepository,
            MedicalTechOutboxEventPublisher outboxEventPublisher, AiSceneClient aiSceneClient,
            MedicalRecordArchiveReadinessClient archiveReadinessClient,
            PatientServiceClient patientServiceClient, ObjectMapper objectMapper,
            NotificationPublishClient notificationPublishClient) {
        this.taskRepository = taskRepository;
        this.aiReportRepository = aiReportRepository;
        this.finalResultRepository = finalResultRepository;
        this.imageAnalysisRepository = imageAnalysisRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.aiSceneClient = aiSceneClient;
        this.archiveReadinessClient = archiveReadinessClient;
        this.patientServiceClient = patientServiceClient;
        this.objectMapper = objectMapper;
        this.notificationPublishClient = notificationPublishClient;
    }

    @Transactional
    public MedicalTechTaskResponse applyPaymentSucceeded(ApplyPaymentSucceededEventRequest request) {
        MedicalTechTaskType taskType = parseSupportedType(request.businessType());
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId());
        return taskRepository.findByPaymentRecordId(request.paymentRecordId())
                .or(() -> taskRepository.findByChargeBillId(request.chargeBillId()))
                .map(this::toTaskResponse)
                .orElseGet(() -> createTask(request, taskType));
    }

    @Transactional
    public MedicalTechTaskResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        parseSupportedType(request.businessType());
        if (isDuplicateEvent(request.eventId())) {
            return refundTargetTask(request).map(this::toTaskResponse)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId(),
                request.eventType(), "medical-tech.apply-refund-terminal");
        MedicalTechTask task = refundTargetTask(request)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!task.getPatientId().equals(request.patientId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "refund event patient mismatch");
        }
        if ("RefundSucceededEvent".equals(request.eventType())) {
            if (task.getStatus() != MedicalTechTaskStatus.COMPLETED
                    && task.getStatus() != MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED
                    && task.getStatus() != MedicalTechTaskStatus.MANUAL_CLOSED) {
                task.setStatus(MedicalTechTaskStatus.CANCELLED);
            }
            publishRefundCompleted(task, request);
            syncMedicalTechArchiveReadiness(task);
            return toTaskResponse(task);
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())) {
            if (task.getStatus() != MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED) {
                task.setStatus(MedicalTechTaskStatus.MANUAL_CLOSED);
            }
            publishRefundManualClosed(task, request);
            syncMedicalTechArchiveReadiness(task);
            return toTaskResponse(task);
        }
        if ("RefundRejectedEvent".equals(request.eventType()) || "RefundFailedEvent".equals(request.eventType())) {
            publishRefundNotCompleted(task, request);
            return toTaskResponse(task);
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    @Transactional(readOnly = true)
    public MedicalTechTaskResponse getTask(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        return toTaskResponse(task);
    }

    @Transactional(readOnly = true)
    public List<MedicalTechTaskResponse> listMine(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return taskRepository.findByPatientIdOrderByCreatedAtDesc(currentUser.getPatientId()).stream()
                .map(this::toTaskResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<MedicalTechTaskResponse> listByType(CurrentUserInfo currentUser, MedicalTechTaskType taskType) {
        requireTaskTypeRole(currentUser, taskType);
        return taskRepository.findByTaskTypeOrderByCreatedAtDesc(taskType).stream()
                .map(this::toTaskResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<MedicalTechTaskResponse> listVisitResults(CurrentUserInfo currentUser, Long visitCaseId) {
        if (visitCaseId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        if (!"DOCTOR".equals(currentUser.getActiveRole()) && !"ADMIN".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only doctor can read visit medical tech results");
        }
        List<MedicalTechTask> tasks = taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId);
        if ("DOCTOR".equals(currentUser.getActiveRole())) {
            requireVisitResultsOwner(currentUser, tasks);
        }
        return tasks.stream().map(this::toTaskResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<VisitFinalResultResponse> getVisitFinalResults(Long visitCaseId, InternalActorEnvelope actor) {
        if (visitCaseId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封");
        }
        String role = actor.role().trim().toUpperCase(Locale.ROOT);
        Long expectedDoctorStaffId;
        if ("DOCTOR".equals(role)) {
            if (actor.staffId() == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生身份缺少 staffId");
            }
            expectedDoctorStaffId = actor.staffId();
        } else if ("ADMIN".equals(role)) {
            if (actor.targetDoctorStaffId() == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员必须指定目标就诊医生");
            }
            expectedDoctorStaffId = actor.targetDoctorStaffId();
        } else {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅医生或管理员可读取就诊最终结果");
        }
        List<MedicalTechTask> tasks = taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId);
        for (MedicalTechTask task : tasks) {
            if (task.getDoctorStaffId() == null || !task.getDoctorStaffId().equals(expectedDoctorStaffId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "医生只能读取本人就诊的检查检验结果");
            }
        }
        return tasks.stream()
                .map(task -> finalResultRepository.findByTaskId(task.getId())
                        .map(result -> toVisitFinalResultResponse(task, result))
                        .orElse(null))
                .filter(Objects::nonNull)
                .toList();
    }

    @Transactional
    public MedicalTechTaskResponse collectSample(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        if (!task.requiresSample()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "examination task does not require sample");
        }
        requireStatus(task, MedicalTechTaskStatus.CREATED);
        task.setSampleCollectedAt(LocalDateTime.now());
        task.setSampleCollectorStaffId(staffId(currentUser));
        task.setStatus(MedicalTechTaskStatus.SAMPLE_COLLECTED);
        return toTaskResponse(task);
    }

    @Transactional
    public MedicalTechTaskResponse accept(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        if (task.requiresSample()) {
            requireStatus(task, MedicalTechTaskStatus.SAMPLE_COLLECTED);
        } else {
            requireStatus(task, MedicalTechTaskStatus.CREATED);
        }
        task.setAcceptedAt(LocalDateTime.now());
        task.setAcceptedByStaffId(staffId(currentUser));
        task.setStatus(MedicalTechTaskStatus.ACCEPTED);
        return toTaskResponse(task);
    }

    @Transactional
    public MedicalTechTaskResponse start(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.ACCEPTED);
        task.setStartedAt(LocalDateTime.now());
        task.setStartedByStaffId(staffId(currentUser));
        task.setStatus(MedicalTechTaskStatus.IN_PROGRESS);
        return toTaskResponse(task);
    }

    @Transactional
    public MedicalTechTaskResponse complete(CurrentUserInfo currentUser, Long taskId, CompleteTaskRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.IN_PROGRESS);
        task.setCompletedAt(LocalDateTime.now());
        task.setCompletedByStaffId(staffId(currentUser));
        task.setExecutionSummary(request.executionSummary());
        task.setStatus(MedicalTechTaskStatus.COMPLETED);
        return toTaskResponse(task);
    }

    @Transactional
    public AiPreliminaryReportResponse createAiReport(CurrentUserInfo currentUser, Long taskId,
            CreateAiPreliminaryReportRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.COMPLETED);
        AiPreliminaryReport report = new AiPreliminaryReport();
        report.setTaskId(taskId);
        report.setReportContent(request.reportContent());
        report.setSource(request.source() == null || request.source().isBlank() ? "manual" : request.source());
        report.setStatus(AiReportStatus.READY_FOR_REVIEW);
        aiReportRepository.save(report);
        return toAiReportResponse(report);
    }

    @Transactional(readOnly = true)
    public List<AiPreliminaryReportResponse> listAiReports(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireEvidenceReadAccess(currentUser, task);
        return aiReportRepository.findByTaskIdOrderByCreatedAtDesc(taskId).stream()
                .map(this::toAiReportResponse)
                .toList();
    }

    @Transactional
    public AiPreliminaryReportResponse requestAiReport(CurrentUserInfo currentUser, Long taskId,
            RequestAiReportRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.COMPLETED);
        String scenario = task.getTaskType() == MedicalTechTaskType.EXAMINATION
                ? "EXAMINATION_REPORT_ASSIST" : "LAB_REPORT_ASSIST";
        return saveAiGeneratedReport(task, scenario, currentUser, request);
    }

    @Transactional
    public ImageAiAnalysisResponse requestImageAnalysis(CurrentUserInfo currentUser, Long taskId,
            RequestAiReportRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.COMPLETED);
        if (task.getTaskType() != MedicalTechTaskType.EXAMINATION) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "image analysis is only available for examination tasks");
        }
        return saveImageAnalysis(task, currentUser, request);
    }

    @Transactional(readOnly = true)
    public List<ImageAiAnalysisResponse> listImageAnalyses(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
        requireEvidenceReadAccess(currentUser, task);
        if (task.getTaskType() != MedicalTechTaskType.EXAMINATION) {
            return List.of();
        }
        return imageAnalysisRepository.findByTaskIdOrderByCreatedAtDesc(taskId).stream()
                .map(this::toImageAnalysisResponse)
                .toList();
    }

    @Transactional
    public AiPreliminaryReportResponse reviewAiReport(CurrentUserInfo currentUser, Long reportId,
            ReviewAiReportRequest request) {
        AiPreliminaryReport report = aiReportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireTaskRole(currentUser, requireTask(report.getTaskId()));
        if (!isReviewable(report.getStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        ReviewAiReportRequest.Action action = request.resolvedAction();
        if (action == ReviewAiReportRequest.Action.MODIFY) {
            if (request.modifiedReportContent() == null || request.modifiedReportContent().isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "modified report content is required");
            }
            report.setReportContent(request.modifiedReportContent().trim());
            report.setStatus(AiReportStatus.MODIFIED_ADOPTED);
        } else if (action == ReviewAiReportRequest.Action.ADOPT) {
            report.setStatus(AiReportStatus.ADOPTED);
        } else {
            report.setStatus(AiReportStatus.REJECTED);
        }
        report.setReviewComment(request.reviewComment());
        report.setReviewedAt(LocalDateTime.now());
        report.setReviewedByStaffId(staffId(currentUser));
        return toAiReportResponse(report);
    }

    @Transactional
    public ImageAiAnalysisResponse reviewImageAnalysis(CurrentUserInfo currentUser, Long analysisId,
            ReviewAiAnalysisRequest request) {
        ImageAiAnalysisRecord analysis = imageAnalysisRepository.findById(analysisId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireTaskRole(currentUser, requireTask(analysis.getTaskId()));
        if (!isReviewable(analysis.getReviewStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (request.version() != null && analysis.getVersion() != null
                && !request.version().equals(analysis.getVersion())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "image analysis version conflict");
        }
        if (request.action() == ReviewAiAnalysisRequest.Action.MODIFY) {
            if (request.modifiedFindingText() == null || request.modifiedFindingText().isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "modified finding text is required");
            }
            analysis.setFindingText(request.modifiedFindingText().trim());
            if (request.modifiedOverlayJson() != null && !request.modifiedOverlayJson().isBlank()) {
                analysis.setOverlayJson(request.modifiedOverlayJson().trim());
            }
            analysis.setReviewStatus(AiReportStatus.MODIFIED_ADOPTED);
        } else if (request.action() == ReviewAiAnalysisRequest.Action.ADOPT) {
            analysis.setReviewStatus(AiReportStatus.ADOPTED);
        } else {
            analysis.setReviewStatus(AiReportStatus.REJECTED);
        }
        analysis.setReviewComment(request.reviewComment());
        analysis.setReviewedAt(LocalDateTime.now());
        analysis.setReviewedByStaffId(staffId(currentUser));
        return toImageAnalysisResponse(analysis);
    }

    @Transactional
    public FinalResultResponse confirmFinalResult(CurrentUserInfo currentUser, Long taskId,
            CreateFinalResultRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireTaskRole(currentUser, task);
        requireStatus(task, MedicalTechTaskStatus.COMPLETED);
        if (finalResultRepository.findByTaskId(taskId).isPresent()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        FinalResult result = new FinalResult();
        result.setTaskId(taskId);
        result.setResultContent(request.resultContent());
        result.setConclusion(request.conclusion());
        result.setConfirmedByStaffId(staffId(currentUser));
        result.setConfirmedAt(LocalDateTime.now());
        finalResultRepository.save(result);
        task.setStatus(MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED);
        publishTaskCompleted(task, result);
        syncMedicalTechArchiveReadiness(task);
        return toFinalResultResponse(result);
    }

    private MedicalTechTaskResponse createTask(ApplyPaymentSucceededEventRequest request,
            MedicalTechTaskType taskType) {
        MedicalTechTask task = new MedicalTechTask();
        task.setTaskNo("MT" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        task.setTaskType(taskType);
        task.setStatus(MedicalTechTaskStatus.CREATED);
        task.setMedicalOrderId(request.medicalOrderId() == null ? request.businessId() : request.medicalOrderId());
        task.setVisitCaseId(request.visitCaseId());
        task.setRegistrationId(request.registrationId());
        task.setPatientId(request.patientId());
        task.setDoctorStaffId(request.doctorStaffId());
        task.setDoctorProfileId(request.doctorProfileId());
        task.setDepartmentId(request.departmentId());
        task.setDepartmentName(request.departmentName());
        task.setChargeBillId(request.chargeBillId());
        task.setPaymentRecordId(request.paymentRecordId());
        task.setItemId(request.itemId());
        task.setItemName(request.itemName() == null || request.itemName().isBlank()
                ? defaultItemName(taskType) : request.itemName());
        taskRepository.save(task);
        if (task.getVisitCaseId() != null) {
            archiveReadinessClient.markMedicalTechResultPending(task);
        }
        publishTaskCreated(task, request);
        return toTaskResponse(task);
    }

    private void syncMedicalTechArchiveReadiness(MedicalTechTask task) {
        if (task.getVisitCaseId() == null) {
            return;
        }
        boolean hasUnfinishedTask = taskRepository.existsByVisitCaseIdAndStatusNotIn(task.getVisitCaseId(),
                ARCHIVE_TERMINAL_STATUSES);
        if (!hasUnfinishedTask) {
            archiveReadinessClient.markMedicalTechResultCompleted(task);
        }
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId) {
        recordInboxIfNew(eventId, aggregateId, traceId,
                "PaymentSucceededEvent", "medical-tech.apply-payment-succeeded");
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
                        "medical-tech.apply-payment-succeeded")
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "medical-tech.apply-refund-terminal"));
    }

    private java.util.Optional<MedicalTechTask> refundTargetTask(ApplyRefundTerminalEventRequest request) {
        return taskRepository.findByChargeBillId(request.chargeBillId())
                .or(() -> request.paymentRecordId() == null
                        ? java.util.Optional.empty()
                        : taskRepository.findByPaymentRecordId(request.paymentRecordId()));
    }

    private MedicalTechTaskType parseSupportedType(String businessType) {
        try {
            MedicalTechTaskType taskType = MedicalTechTaskType.valueOf(businessType);
            if (taskType == MedicalTechTaskType.EXAMINATION || taskType == MedicalTechTaskType.LAB_TEST) {
                return taskType;
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported medical tech payment type");
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported medical tech payment type");
    }

    private String defaultItemName(MedicalTechTaskType taskType) {
        return taskType == MedicalTechTaskType.EXAMINATION ? "检查项目" : "检验项目";
    }

    private MedicalTechTask requireTask(Long taskId) {
        return taskRepository.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void requireStatus(MedicalTechTask task, MedicalTechTaskStatus expected) {
        if (task.getStatus() != expected) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private Long staffId(CurrentUserInfo currentUser) {
        return currentUser == null ? null : currentUser.getStaffId();
    }

    private void requireTaskRole(CurrentUserInfo currentUser, MedicalTechTask task) {
        requireTaskTypeRole(currentUser, task.getTaskType());
    }

    private void requireEvidenceReadAccess(CurrentUserInfo currentUser, MedicalTechTask task) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String activeRole = currentUser.getActiveRole();
        if ("DOCTOR".equals(activeRole) || "ADMIN".equals(activeRole)) {
            if ("DOCTOR".equals(activeRole)) {
                requireDoctorOwnsTask(currentUser, task);
            }
            return;
        }
        requireTaskRole(currentUser, task);
    }

    private void requireVisitResultsOwner(CurrentUserInfo currentUser, List<MedicalTechTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        for (MedicalTechTask task : tasks) {
            requireDoctorOwnsTask(currentUser, task);
        }
    }

    private void requireDoctorOwnsTask(CurrentUserInfo currentUser, MedicalTechTask task) {
        Long currentStaffId = staffId(currentUser);
        if (currentStaffId == null || task.getDoctorStaffId() == null
                || !task.getDoctorStaffId().equals(currentStaffId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "doctor can only read medical tech results for own visit cases");
        }
    }

    private void requireTaskTypeRole(CurrentUserInfo currentUser, MedicalTechTaskType taskType) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String activeRole = currentUser.getActiveRole();
        if ("MEDICAL_TECH".equals(activeRole)) {
            return;
        }
        if (taskType == MedicalTechTaskType.EXAMINATION && "EXAM_DOCTOR".equals(activeRole)) {
            return;
        }
        if (taskType == MedicalTechTaskType.LAB_TEST && "LAB_DOCTOR".equals(activeRole)) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "medical tech role cannot operate this task type");
    }

    private AiPreliminaryReportResponse saveAiGeneratedReport(MedicalTechTask task, String scenario,
            CurrentUserInfo currentUser, RequestAiReportRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("taskId", task.getId());
        input.put("taskType", task.getTaskType().name());
        input.put("medicalOrderId", task.getMedicalOrderId());
        input.put("visitCaseId", task.getVisitCaseId());
        input.put("patientId", task.getPatientId());
        input.put("itemId", task.getItemId());
        input.put("itemName", task.getItemName());
        input.put("executionSummary", task.getExecutionSummary());
        if (request != null && request.extraInput() != null) {
            input.putAll(request.extraInput());
        }
        AiSceneInvokeResponse ai = invokeAiWithFallback(scenario, "MEDICAL_TECH_TASK",
                String.valueOf(task.getId()), task.getPatientId(), staffId(currentUser), input,
                Map.of("impression", "AI初步报告暂不可用，已生成降级报告，请医技人员结合执行记录人工复核。"));

        AiPreliminaryReport report = new AiPreliminaryReport();
        report.setTaskId(task.getId());
        report.setReportContent(reportContent(ai));
        report.setSource(isAiFallback(ai) ? "ai-fallback" : "ai-service");
        report.setAiRecordId(ai.aiRecordId());
        report.setAiRecordNo(ai.aiRecordNo());
        report.setAiScenario(ai.scenario());
        report.setStructuredResultJson(write(ai.result()));
        report.setStatus(isAiFallback(ai) ? AiReportStatus.DEGRADED_READY_FOR_REVIEW
                : AiReportStatus.READY_FOR_REVIEW);
        aiReportRepository.save(report);
        return toAiReportResponse(report);
    }

    private ImageAiAnalysisResponse saveImageAnalysis(MedicalTechTask task, CurrentUserInfo currentUser,
            RequestAiReportRequest request) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("taskId", task.getId());
        input.put("taskType", task.getTaskType().name());
        input.put("medicalOrderId", task.getMedicalOrderId());
        input.put("visitCaseId", task.getVisitCaseId());
        input.put("patientId", task.getPatientId());
        input.put("itemName", task.getItemName());
        if (request != null && request.extraInput() != null) {
            input.putAll(request.extraInput());
        }
        Object imageIdValue = input.get("imageId");
        if (imageIdValue == null || imageIdValue.toString().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "imageId is required for image analysis");
        }
        String imageId = imageIdValue.toString().trim();
        AiSceneInvokeResponse ai = invokeAiWithFallback("IMAGE_ANALYSIS", "IMAGE_ATTACHMENT",
                imageId, task.getPatientId(), staffId(currentUser), input,
                Map.of("findings", List.of("AI影像分析暂不可用，请医技人员人工判读。"),
                        "riskLevel", "LOW", "confidence", "FALLBACK"));

        ImageAiAnalysisRecord analysis = new ImageAiAnalysisRecord();
        analysis.setTaskId(task.getId());
        analysis.setImageId(imageId);
        analysis.setFindingText(findingText(ai));
        analysis.setRiskLevel(text(ai.result().get("riskLevel"), "LOW"));
        analysis.setConfidence(text(ai.result().get("confidence"), "MODEL_UNSPECIFIED"));
        analysis.setOverlaySchemaVersion("1.0");
        analysis.setOverlayCoordinateSystem("NORMALIZED");
        analysis.setOverlayJson(write(overlay(ai, imageId)));
        analysis.setSource(isAiFallback(ai) ? "ai-fallback" : "ai-service");
        analysis.setReviewStatus(isAiFallback(ai) ? AiReportStatus.DEGRADED_READY_FOR_REVIEW
                : AiReportStatus.READY_FOR_REVIEW);
        analysis.setAiRecordId(ai.aiRecordId());
        analysis.setAiRecordNo(ai.aiRecordNo());
        analysis.setStructuredResultJson(write(ai.result()));
        imageAnalysisRepository.save(analysis);
        return toImageAnalysisResponse(analysis);
    }

    private AiSceneInvokeResponse invokeAiWithFallback(String scenario, String businessType, String businessId,
            Long patientId, Long operatorStaffId, Map<String, Object> input, Map<String, Object> fallbackResult) {
        try {
            return aiSceneClient.invoke(scenario, businessType, businessId, patientId, operatorStaffId, input);
        } catch (RuntimeException ex) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("fallback", true);
            metadata.put("fallbackReason", ex.getClass().getSimpleName());
            metadata.put("fallbackMessage", ex.getMessage() == null ? "" : ex.getMessage());
            return new AiSceneInvokeResponse(null, null, scenario, "DEGRADED", "FALLBACK",
                    "fallback-medical-tech-v1", false, fallbackResult,
                    List.of("AI服务暂不可用，已生成降级结果供人工复核。"), metadata);
        }
    }

    private boolean isAiFallback(AiSceneInvokeResponse ai) {
        return ai != null && ("DEGRADED".equals(ai.status()) || "FALLBACK".equals(ai.mode()));
    }

    private String reportContent(AiSceneInvokeResponse ai) {
        Object impression = ai.result().get("impression");
        if (impression == null) {
            impression = ai.result().get("interpretation");
        }
        if (impression == null) {
            impression = ai.result().get("findings");
        }
        return impression == null ? "AI 已生成结构化初步报告，请医技人员复核。" : String.valueOf(impression);
    }

    private String findingText(AiSceneInvokeResponse ai) {
        Object findings = ai.result().get("findings");
        if (findings instanceof List<?> list && !list.isEmpty()) {
            return String.join("；", list.stream().map(String::valueOf).toList());
        }
        return text(findings, "AI 影像分析已生成，请医技人员复核。");
    }

    private Map<String, Object> overlay(AiSceneInvokeResponse ai, String imageId) {
        Map<String, Object> overlay = new LinkedHashMap<>();
        overlay.put("schemaVersion", "1.0");
        overlay.put("coordinateSystem", "NORMALIZED");
        overlay.put("imageId", imageId);
        overlay.put("imageWidth", 1);
        overlay.put("imageHeight", 1);
        overlay.put("layers", List.of("lung-field", "mediastinum"));
        overlay.put("boxes", List.of(Map.of(
                "label", "肺野区域",
                "x", 0.12,
                "y", 0.18,
                "width", 0.72,
                "height", 0.58,
                "confidence", 0.86)));
        overlay.put("masks", List.of());
        overlay.put("heatmaps", List.of());
        overlay.put("labels", ai.result().getOrDefault("overlayHints", List.of("肺野区域")));
        overlay.put("confidence", text(ai.result().get("confidence"), "MODEL_UNSPECIFIED"));
        overlay.put("checksum", UUID.nameUUIDFromBytes((imageId + ":" + ai.aiRecordNo()).getBytes()).toString());
        return overlay;
    }

    private String text(Object value, String fallback) {
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private boolean isReviewable(AiReportStatus status) {
        return status == AiReportStatus.READY_FOR_REVIEW
                || status == AiReportStatus.PENDING_REVIEW
                || status == AiReportStatus.PARSE_FAILED_REVIEWABLE
                || status == AiReportStatus.DEGRADED_READY_FOR_REVIEW;
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "medical tech ai report serialize failed");
        }
    }

    private void publishTaskCompleted(MedicalTechTask task, FinalResult result) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("medicalTechTaskId", task.getId());
        payload.put("taskType", task.getTaskType().name());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("registrationId", task.getRegistrationId());
        payload.put("patientId", task.getPatientId());
        payload.put("finalResultId", result.getId());
        payload.put("conclusion", result.getConclusion());
        payload.put("confirmedAt", result.getConfirmedAt().toString());
        outboxEventPublisher.publish("MedicalTechTaskCompletedEvent", "MedicalTechTask", task.getId(),
                task.getVersion(), "medical-tech.task.completed.v1", payload);
        publishTaskCompletedNotification(task, result);
    }

    private void publishTaskCompletedNotification(MedicalTechTask task, FinalResult result) {
        String sourceEventId = "medical-tech-task-completed:" + task.getId() + ":" + result.getId();
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    sourceEventId,
                    "MedicalTechTaskCompletedEvent",
                    null,
                    null,
                    "medical-tech-service",
                    "MEDICAL_TECH_RESULT_COMPLETED",
                    null,
                    null,
                    task.getDoctorStaffId(),
                    "DOCTOR",
                    task.getDepartmentId(),
                    task.getVisitCaseId(),
                    "检查/检验结果已完成",
                    task.getItemName() + " 已完成复核：" + result.getConclusion(),
                    "INFO",
                    task.getTaskType().name(),
                    String.valueOf(task.getId()),
                    "medical-tech-completed:" + task.getId()), sourceEventId,
                    "notification:medical-tech-completed:" + task.getId());
        } catch (RuntimeException ex) {
            log.warn("Failed to publish medical tech completion notification taskId={}", task.getId(), ex);
        }
    }

    private void publishTaskCreated(MedicalTechTask task, ApplyPaymentSucceededEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("doctorStaffId", request.doctorStaffId());
        payload.put("doctorProfileId", request.doctorProfileId());
        payload.put("departmentId", request.departmentId());
        payload.put("departmentName", request.departmentName());
        payload.put("paidAmount", request.paidAmount());
        payload.put("paidAt", request.paidAt() == null ? null : request.paidAt().toString());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("MedicalTechTaskCreatedEvent", "MedicalTechTask", task.getId(),
                task.getVersion(), "medical-tech.task.created.v1", payload);
    }

    private void publishRefundCompleted(MedicalTechTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("MedicalTechRefundCompletedEvent", "MedicalTechTask", task.getId(),
                task.getVersion(), "medical-tech.refund.completed.v1", payload);
    }

    private void publishRefundManualClosed(MedicalTechTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("MedicalTechRefundManualClosedEvent", "MedicalTechTask", task.getId(),
                task.getVersion(), "medical-tech.refund.manual-closed.v1", payload);
    }

    private void publishRefundNotCompleted(MedicalTechTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("MedicalTechRefundNotCompletedEvent", "MedicalTechTask", task.getId(),
                task.getVersion(), "medical-tech.refund.not-completed.v1", payload);
    }

    private Map<String, Object> taskPayload(MedicalTechTask task) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("medicalTechTaskId", task.getId());
        payload.put("taskId", task.getId());
        payload.put("taskNo", task.getTaskNo());
        payload.put("taskType", task.getTaskType().name());
        payload.put("status", task.getStatus().name());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("registrationId", task.getRegistrationId());
        payload.put("patientId", task.getPatientId());
        payload.put("doctorStaffId", task.getDoctorStaffId());
        payload.put("doctorProfileId", task.getDoctorProfileId());
        payload.put("departmentId", task.getDepartmentId());
        payload.put("departmentName", task.getDepartmentName());
        payload.put("chargeBillId", task.getChargeBillId());
        payload.put("paymentRecordId", task.getPaymentRecordId());
        payload.put("itemId", task.getItemId());
        payload.put("itemName", task.getItemName());
        return payload;
    }

    private MedicalTechTaskResponse toTaskResponse(MedicalTechTask task) {
        return new MedicalTechTaskResponse(task.getId(), task.getTaskNo(), task.getTaskType(), task.getStatus(),
                task.getMedicalOrderId(), task.getVisitCaseId(), task.getRegistrationId(), task.getPatientId(),
                patientServiceClient.patientName(task.getPatientId(), "medical-tech-task-" + task.getId()),
                task.getDoctorStaffId(), task.getDoctorProfileId(), task.getDepartmentId(), task.getDepartmentName(),
                task.getChargeBillId(), task.getPaymentRecordId(), task.getItemId(), task.getItemName(),
                task.getSampleCollectedAt(), task.getAcceptedAt(), task.getStartedAt(), task.getCompletedAt(),
                task.getExecutionSummary(), task.getVersion(), finalResultRepository.findByTaskId(task.getId())
                        .map(this::toFinalResultResponse)
                        .orElse(null));
    }

    private AiPreliminaryReportResponse toAiReportResponse(AiPreliminaryReport report) {
        return new AiPreliminaryReportResponse(report.getId(), report.getTaskId(), report.getReportContent(),
                report.getSource(), report.getAiRecordId(), report.getAiRecordNo(), report.getAiScenario(),
                report.getStructuredResultJson(), report.getStatus(), report.getReviewComment(),
                report.getReviewedByStaffId(), report.getReviewedAt(), report.getVersion());
    }

    private ImageAiAnalysisResponse toImageAnalysisResponse(ImageAiAnalysisRecord analysis) {
        return new ImageAiAnalysisResponse(analysis.getId(), analysis.getTaskId(), analysis.getImageId(),
                analysis.getFindingText(), analysis.getRiskLevel(), analysis.getConfidence(),
                analysis.getOverlayJson(), analysis.getOverlaySchemaVersion(),
                analysis.getOverlayCoordinateSystem(), analysis.getSource(), analysis.getReviewStatus(),
                analysis.getAiRecordId(), analysis.getAiRecordNo(), analysis.getStructuredResultJson(),
                analysis.getReviewComment(), analysis.getReviewedByStaffId(), analysis.getReviewedAt(),
                analysis.getVersion());
    }

    private FinalResultResponse toFinalResultResponse(FinalResult result) {
        return new FinalResultResponse(result.getId(), result.getTaskId(), result.getResultContent(),
                result.getConclusion(), result.getConfirmedByStaffId(), result.getConfirmedAt(),
                result.getVersion());
    }

    private VisitFinalResultResponse toVisitFinalResultResponse(MedicalTechTask task, FinalResult result) {
        return new VisitFinalResultResponse(task.getId(), task.getTaskNo(), task.getItemName(), task.getTaskType(),
                result.getResultContent(), result.getConclusion(), result.getConfirmedAt());
    }
}

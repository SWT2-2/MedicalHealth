package com.neusoft.cloudclinic.medicaltech.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicaltech.domain.AiPreliminaryReport;
import com.neusoft.cloudclinic.medicaltech.domain.AiReportStatus;
import com.neusoft.cloudclinic.medicaltech.domain.FinalResult;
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
import com.neusoft.cloudclinic.medicaltech.dto.MedicalTechTaskResponse;
import com.neusoft.cloudclinic.medicaltech.dto.RequestAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.medicaltech.infrastructure.ai.AiSceneInvokeResponse;
import com.neusoft.cloudclinic.medicaltech.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.medicaltech.repository.AiPreliminaryReportRepository;
import com.neusoft.cloudclinic.medicaltech.repository.FinalResultRepository;
import com.neusoft.cloudclinic.medicaltech.repository.MedicalTechTaskRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MedicalTechApplicationService {

    private final MedicalTechTaskRepository taskRepository;
    private final AiPreliminaryReportRepository aiReportRepository;
    private final FinalResultRepository finalResultRepository;
    private final InboxEventRepository inboxEventRepository;
    private final MedicalTechOutboxEventPublisher outboxEventPublisher;
    private final AiSceneClient aiSceneClient;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;
    private final ObjectMapper objectMapper;

    public MedicalTechApplicationService(MedicalTechTaskRepository taskRepository,
            AiPreliminaryReportRepository aiReportRepository, FinalResultRepository finalResultRepository,
            InboxEventRepository inboxEventRepository, MedicalTechOutboxEventPublisher outboxEventPublisher,
            AiSceneClient aiSceneClient, MedicalRecordArchiveReadinessClient archiveReadinessClient,
            ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.aiReportRepository = aiReportRepository;
        this.finalResultRepository = finalResultRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.aiSceneClient = aiSceneClient;
        this.archiveReadinessClient = archiveReadinessClient;
        this.objectMapper = objectMapper;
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
            return toTaskResponse(task);
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())) {
            if (task.getStatus() != MedicalTechTaskStatus.FINAL_RESULT_CONFIRMED) {
                task.setStatus(MedicalTechTaskStatus.MANUAL_CLOSED);
            }
            publishRefundManualClosed(task, request);
            return toTaskResponse(task);
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    @Transactional(readOnly = true)
    public MedicalTechTaskResponse getTask(Long taskId) {
        return toTaskResponse(requireTask(taskId));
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
    public List<MedicalTechTaskResponse> listByType(MedicalTechTaskType taskType) {
        return taskRepository.findByTaskTypeOrderByCreatedAtDesc(taskType).stream()
                .map(this::toTaskResponse).toList();
    }

    @Transactional
    public MedicalTechTaskResponse collectSample(CurrentUserInfo currentUser, Long taskId) {
        MedicalTechTask task = requireTask(taskId);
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
        requireStatus(task, MedicalTechTaskStatus.ACCEPTED);
        task.setStartedAt(LocalDateTime.now());
        task.setStartedByStaffId(staffId(currentUser));
        task.setStatus(MedicalTechTaskStatus.IN_PROGRESS);
        return toTaskResponse(task);
    }

    @Transactional
    public MedicalTechTaskResponse complete(CurrentUserInfo currentUser, Long taskId, CompleteTaskRequest request) {
        MedicalTechTask task = requireTask(taskId);
        requireStatus(task, MedicalTechTaskStatus.IN_PROGRESS);
        task.setCompletedAt(LocalDateTime.now());
        task.setCompletedByStaffId(staffId(currentUser));
        task.setExecutionSummary(request.executionSummary());
        task.setStatus(MedicalTechTaskStatus.COMPLETED);
        return toTaskResponse(task);
    }

    @Transactional
    public AiPreliminaryReportResponse createAiReport(Long taskId, CreateAiPreliminaryReportRequest request) {
        requireTask(taskId);
        AiPreliminaryReport report = new AiPreliminaryReport();
        report.setTaskId(taskId);
        report.setReportContent(request.reportContent());
        report.setSource(request.source() == null || request.source().isBlank() ? "mock-ai" : request.source());
        report.setStatus(AiReportStatus.PENDING_REVIEW);
        aiReportRepository.save(report);
        return toAiReportResponse(report);
    }

    @Transactional
    public AiPreliminaryReportResponse requestAiReport(CurrentUserInfo currentUser, Long taskId,
            RequestAiReportRequest request) {
        MedicalTechTask task = requireTask(taskId);
        String scenario = task.getTaskType() == MedicalTechTaskType.EXAMINATION
                ? "EXAMINATION_REPORT_ASSIST" : "LAB_REPORT_ASSIST";
        return saveAiGeneratedReport(task, scenario, currentUser, request);
    }

    @Transactional
    public AiPreliminaryReportResponse requestImageAnalysis(CurrentUserInfo currentUser, Long taskId,
            RequestAiReportRequest request) {
        MedicalTechTask task = requireTask(taskId);
        if (task.getTaskType() != MedicalTechTaskType.EXAMINATION) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "image analysis is only available for examination tasks");
        }
        return saveAiGeneratedReport(task, "IMAGE_ANALYSIS", currentUser, request);
    }

    @Transactional
    public AiPreliminaryReportResponse reviewAiReport(CurrentUserInfo currentUser, Long reportId,
            ReviewAiReportRequest request) {
        AiPreliminaryReport report = aiReportRepository.findById(reportId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (report.getStatus() != AiReportStatus.PENDING_REVIEW) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        report.setStatus(Boolean.TRUE.equals(request.approved()) ? AiReportStatus.APPROVED : AiReportStatus.REJECTED);
        report.setReviewComment(request.reviewComment());
        report.setReviewedAt(LocalDateTime.now());
        report.setReviewedByStaffId(staffId(currentUser));
        return toAiReportResponse(report);
    }

    @Transactional
    public FinalResultResponse confirmFinalResult(CurrentUserInfo currentUser, Long taskId,
            CreateFinalResultRequest request) {
        MedicalTechTask task = requireTask(taskId);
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
        archiveReadinessClient.markMedicalTechResultCompleted(task);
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
        task.setChargeBillId(request.chargeBillId());
        task.setPaymentRecordId(request.paymentRecordId());
        task.setItemId(request.itemId());
        task.setItemName(request.itemName() == null || request.itemName().isBlank()
                ? defaultItemName(taskType) : request.itemName());
        taskRepository.save(task);
        publishTaskCreated(task, request);
        return toTaskResponse(task);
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
        AiSceneInvokeResponse ai = aiSceneClient.invoke(scenario, "MEDICAL_TECH_TASK",
                String.valueOf(task.getId()), task.getPatientId(), staffId(currentUser), input,
                request != null && Boolean.TRUE.equals(request.forceDegraded()));

        AiPreliminaryReport report = new AiPreliminaryReport();
        report.setTaskId(task.getId());
        report.setReportContent(reportContent(ai));
        report.setSource("ai-service");
        report.setAiRecordId(ai.aiRecordId());
        report.setAiRecordNo(ai.aiRecordNo());
        report.setAiScenario(ai.scenario());
        report.setStructuredResultJson(write(ai.result()));
        report.setStatus(AiReportStatus.PENDING_REVIEW);
        aiReportRepository.save(report);
        return toAiReportResponse(report);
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
        payload.put("chargeBillId", task.getChargeBillId());
        payload.put("paymentRecordId", task.getPaymentRecordId());
        payload.put("itemId", task.getItemId());
        payload.put("itemName", task.getItemName());
        return payload;
    }

    private MedicalTechTaskResponse toTaskResponse(MedicalTechTask task) {
        return new MedicalTechTaskResponse(task.getId(), task.getTaskNo(), task.getTaskType(), task.getStatus(),
                task.getMedicalOrderId(), task.getVisitCaseId(), task.getRegistrationId(), task.getPatientId(),
                task.getChargeBillId(), task.getPaymentRecordId(), task.getItemId(), task.getItemName(),
                task.getSampleCollectedAt(), task.getAcceptedAt(), task.getStartedAt(), task.getCompletedAt(),
                task.getExecutionSummary(), task.getVersion());
    }

    private AiPreliminaryReportResponse toAiReportResponse(AiPreliminaryReport report) {
        return new AiPreliminaryReportResponse(report.getId(), report.getTaskId(), report.getReportContent(),
                report.getSource(), report.getAiRecordId(), report.getAiRecordNo(), report.getAiScenario(),
                report.getStructuredResultJson(), report.getStatus(), report.getReviewComment(),
                report.getReviewedByStaffId(), report.getReviewedAt(), report.getVersion());
    }

    private FinalResultResponse toFinalResultResponse(FinalResult result) {
        return new FinalResultResponse(result.getId(), result.getTaskId(), result.getResultContent(),
                result.getConclusion(), result.getConfirmedByStaffId(), result.getConfirmedAt(),
                result.getVersion());
    }
}

package com.neusoft.cloudclinic.treatment.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentExecutionRecordStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentManualReviewRecord;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTask;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskStatus;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import com.neusoft.cloudclinic.treatment.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.treatment.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.treatment.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.treatment.dto.CorrectTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.CreateTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.ResolveManualReviewRequest;
import com.neusoft.cloudclinic.treatment.dto.TreatmentExecutionRecordResponse;
import com.neusoft.cloudclinic.treatment.dto.TreatmentManualReviewResponse;
import com.neusoft.cloudclinic.treatment.dto.TreatmentTaskResponse;
import com.neusoft.cloudclinic.treatment.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.treatment.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.treatment.repository.TreatmentExecutionRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentManualReviewRecordRepository;
import com.neusoft.cloudclinic.treatment.repository.TreatmentTaskRepository;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TreatmentApplicationService {

    private static final Logger log = LoggerFactory.getLogger(TreatmentApplicationService.class);
    private static final Set<TreatmentTaskStatus> ARCHIVE_TERMINAL_STATUSES = Set.of(
            TreatmentTaskStatus.COMPLETED,
            TreatmentTaskStatus.CANCELLED,
            TreatmentTaskStatus.MANUAL_CLOSED);

    private final TreatmentTaskRepository taskRepository;
    private final TreatmentExecutionRecordRepository recordRepository;
    private final TreatmentManualReviewRecordRepository manualReviewRecordRepository;
    private final InboxEventRepository inboxEventRepository;
    private final TreatmentOutboxEventPublisher outboxEventPublisher;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;
    private final PatientServiceClient patientServiceClient;
    private final NotificationPublishClient notificationPublishClient;

    public TreatmentApplicationService(TreatmentTaskRepository taskRepository,
            TreatmentExecutionRecordRepository recordRepository,
            TreatmentManualReviewRecordRepository manualReviewRecordRepository,
            InboxEventRepository inboxEventRepository,
            TreatmentOutboxEventPublisher outboxEventPublisher,
            MedicalRecordArchiveReadinessClient archiveReadinessClient,
            PatientServiceClient patientServiceClient,
            NotificationPublishClient notificationPublishClient) {
        this.taskRepository = taskRepository;
        this.recordRepository = recordRepository;
        this.manualReviewRecordRepository = manualReviewRecordRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.archiveReadinessClient = archiveReadinessClient;
        this.patientServiceClient = patientServiceClient;
        this.notificationPublishClient = notificationPublishClient;
    }

    @Transactional
    public TreatmentTaskResponse applyPaymentSucceeded(ApplyPaymentSucceededEventRequest request) {
        TreatmentTaskType taskType = parseSupportedType(request.businessType());
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId());
        return taskRepository.findByPaymentRecordId(request.paymentRecordId())
                .or(() -> taskRepository.findByChargeBillId(request.chargeBillId()))
                .map(this::toTaskResponse)
                .orElseGet(() -> createTask(request, taskType));
    }

    @Transactional
    public TreatmentTaskResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        parseSupportedType(request.businessType());
        if (isDuplicateEvent(request.eventId())) {
            return refundTargetTask(request).map(this::toTaskResponse)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId(),
                request.eventType(), "treatment.apply-refund-terminal");
        TreatmentTask task = refundTargetTask(request)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!task.getPatientId().equals(request.patientId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "refund event patient mismatch");
        }
        if ("RefundSucceededEvent".equals(request.eventType())) {
            if (task.getStatus() != TreatmentTaskStatus.COMPLETED
                    && task.getStatus() != TreatmentTaskStatus.MANUAL_CLOSED) {
                task.setStatus(TreatmentTaskStatus.CANCELLED);
            }
            publishRefundCompleted(task, request);
            syncTreatmentArchiveReadiness(task);
            return toTaskResponse(task);
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())) {
            task.setStatus(TreatmentTaskStatus.MANUAL_CLOSED);
            publishRefundManualClosed(task, request);
            syncTreatmentArchiveReadiness(task);
            return toTaskResponse(task);
        }
        if ("RefundRejectedEvent".equals(request.eventType()) || "RefundFailedEvent".equals(request.eventType())) {
            publishRefundNotCompleted(task, request);
            return toTaskResponse(task);
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    @Transactional(readOnly = true)
    public TreatmentTaskResponse getTask(CurrentUserInfo currentUser, Long taskId) {
        requireTreatmentOperator(currentUser);
        return toTaskResponse(requireTask(taskId));
    }

    @Transactional(readOnly = true)
    public List<TreatmentTaskResponse> listMine(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return taskRepository.findByPatientIdOrderByCreatedAtDesc(currentUser.getPatientId()).stream()
                .map(this::toTaskResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<TreatmentTaskResponse> listByType(CurrentUserInfo currentUser, TreatmentTaskType taskType) {
        requireTreatmentOperator(currentUser);
        return taskRepository.findByTaskTypeOrderByCreatedAtDesc(taskType).stream()
                .map(this::toTaskResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<TreatmentTaskResponse> listVisitResults(CurrentUserInfo currentUser, Long visitCaseId) {
        if (visitCaseId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visitCaseId is required");
        }
        requireDoctorOrAdmin(currentUser);
        List<TreatmentTask> tasks = taskRepository.findByVisitCaseIdOrderByCreatedAtDesc(visitCaseId);
        if ("DOCTOR".equals(currentUser.getActiveRole())) {
            requireDoctorOwnsTreatmentTasks(currentUser, tasks);
        }
        return tasks.stream().map(this::toTaskResponse).toList();
    }

    @Transactional
    public TreatmentTaskResponse accept(CurrentUserInfo currentUser, Long taskId) {
        requireTreatmentOperator(currentUser);
        TreatmentTask task = requireTask(taskId);
        requireStatus(task, TreatmentTaskStatus.CREATED);
        task.setAcceptedAt(LocalDateTime.now());
        task.setAcceptedByStaffId(staffId(currentUser));
        task.setStatus(TreatmentTaskStatus.ACCEPTED);
        return toTaskResponse(task);
    }

    @Transactional
    public TreatmentTaskResponse start(CurrentUserInfo currentUser, Long taskId) {
        requireTreatmentOperator(currentUser);
        TreatmentTask task = requireTask(taskId);
        requireStatus(task, TreatmentTaskStatus.ACCEPTED);
        task.setStartedAt(LocalDateTime.now());
        task.setStartedByStaffId(staffId(currentUser));
        task.setStatus(TreatmentTaskStatus.IN_PROGRESS);
        return toTaskResponse(task);
    }

    @Transactional
    public TreatmentTaskResponse complete(CurrentUserInfo currentUser, Long taskId, CompleteTaskRequest request) {
        requireTreatmentOperator(currentUser);
        TreatmentTask task = requireTask(taskId);
        requireStatus(task, TreatmentTaskStatus.IN_PROGRESS);
        task.setCompletedAt(LocalDateTime.now());
        task.setCompletedByStaffId(staffId(currentUser));
        task.setExecutionSummary(request.executionSummary());
        task.setStatus(TreatmentTaskStatus.COMPLETED);

        TreatmentExecutionRecord record = new TreatmentExecutionRecord();
        record.setTaskId(taskId);
        record.setExecutionContent(request.executionSummary());
        record.setMaterialsUsed(request.materialsUsed());
        record.setOperatorStaffId(staffId(currentUser));
        record.setRecordStatus(TreatmentExecutionRecordStatus.CONFIRMED);
        record.setRecordedAt(task.getCompletedAt());
        recordRepository.save(record);

        publishTreatmentCompleted(task, record);
        syncTreatmentArchiveReadiness(task);
        return toTaskResponse(task);
    }

    @Transactional
    public TreatmentExecutionRecordResponse createExecutionRecord(CurrentUserInfo currentUser, Long taskId,
            CreateTreatmentExecutionRecordRequest request) {
        requireTreatmentOperator(currentUser);
        TreatmentTask task = requireTask(taskId);
        if (task.getStatus() != TreatmentTaskStatus.IN_PROGRESS && task.getStatus() != TreatmentTaskStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        TreatmentExecutionRecord record = new TreatmentExecutionRecord();
        record.setTaskId(taskId);
        record.setExecutionContent(request.executionContent());
        record.setMaterialsUsed(request.materialsUsed());
        record.setOperatorStaffId(staffId(currentUser));
        record.setRecordStatus(TreatmentExecutionRecordStatus.CONFIRMED);
        record.setRecordedAt(LocalDateTime.now());
        recordRepository.save(record);
        return toRecordResponse(record);
    }

    @Transactional
    public TreatmentExecutionRecordResponse correctExecutionRecord(CurrentUserInfo currentUser, Long recordId,
            CorrectTreatmentExecutionRecordRequest request) {
        requireTreatmentOperator(currentUser);
        TreatmentExecutionRecord oldRecord = recordRepository.findById(recordId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (oldRecord.getRecordStatus() != TreatmentExecutionRecordStatus.CONFIRMED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        TreatmentTask task = requireTask(oldRecord.getTaskId());
        if (task.getStatus() != TreatmentTaskStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only completed treatment records can be corrected");
        }
        TreatmentExecutionRecord newRecord = new TreatmentExecutionRecord();
        newRecord.setTaskId(oldRecord.getTaskId());
        newRecord.setExecutionContent(request.executionContent());
        newRecord.setMaterialsUsed(request.materialsUsed());
        newRecord.setOperatorStaffId(staffId(currentUser));
        newRecord.setRecordStatus(TreatmentExecutionRecordStatus.CONFIRMED);
        newRecord.setCorrectionReason(request.reason());
        newRecord.setRecordedAt(LocalDateTime.now());
        recordRepository.save(newRecord);

        oldRecord.setRecordStatus(TreatmentExecutionRecordStatus.VOIDED_BY_CORRECTION);
        oldRecord.setCorrectedByRecordId(newRecord.getId());
        oldRecord.setCorrectionReason(request.reason());
        publishTreatmentRecordCorrected(task, oldRecord, newRecord);
        return toRecordResponse(newRecord);
    }

    @Transactional
    public TreatmentManualReviewResponse resolveManualReview(CurrentUserInfo currentUser, Long taskId,
            ResolveManualReviewRequest request) {
        requireTreatmentOperator(currentUser);
        TreatmentTask task = requireTask(taskId);
        if (task.getStatus() == TreatmentTaskStatus.CREATED || task.getStatus() == TreatmentTaskStatus.ACCEPTED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "manual review requires started or completed task");
        }
        if (task.getStatus() == TreatmentTaskStatus.MANUAL_CLOSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        TreatmentManualReviewRecord record = new TreatmentManualReviewRecord();
        record.setTaskId(taskId);
        record.setResolution(request.resolution());
        record.setReason(request.reason());
        record.setFinancialReference(request.financialReference());
        record.setAllowArchive(request.allowArchive());
        record.setResolvedByStaffId(staffId(currentUser));
        record.setResolvedAt(LocalDateTime.now());
        manualReviewRecordRepository.save(record);
        task.setStatus(TreatmentTaskStatus.MANUAL_CLOSED);
        publishManualReviewResolved(task, record);
        syncTreatmentArchiveReadiness(task);
        return toManualReviewResponse(record);
    }

    @Transactional(readOnly = true)
    public List<TreatmentManualReviewResponse> listManualReviews(CurrentUserInfo currentUser, Long taskId) {
        requireTreatmentOperator(currentUser);
        requireTask(taskId);
        return manualReviewRecordRepository.findByTaskIdOrderByResolvedAtDesc(taskId).stream()
                .map(this::toManualReviewResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<TreatmentExecutionRecordResponse> listExecutionRecords(CurrentUserInfo currentUser, Long taskId) {
        TreatmentTask task = requireTask(taskId);
        requireTreatmentEvidenceReadAccess(currentUser, task);
        return recordRepository.findByTaskIdOrderByRecordedAtDesc(taskId).stream()
                .map(this::toRecordResponse).toList();
    }

    private TreatmentTaskResponse createTask(ApplyPaymentSucceededEventRequest request,
            TreatmentTaskType taskType) {
        TreatmentTask task = new TreatmentTask();
        task.setTaskNo("TR" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        task.setTaskType(taskType);
        task.setStatus(TreatmentTaskStatus.CREATED);
        task.setMedicalOrderId(request.medicalOrderId() == null ? request.businessId() : request.medicalOrderId());
        task.setVisitCaseId(request.visitCaseId());
        task.setRegistrationId(request.registrationId());
        task.setPatientId(request.patientId());
        task.setDoctorStaffId(request.doctorStaffId());
        task.setChargeBillId(request.chargeBillId());
        task.setPaymentRecordId(request.paymentRecordId());
        task.setItemId(request.itemId());
        task.setItemName(request.itemName() == null || request.itemName().isBlank()
                ? defaultItemName(taskType) : request.itemName());
        taskRepository.save(task);
        if (task.getVisitCaseId() != null) {
            archiveReadinessClient.markTreatmentPending(task);
        }
        publishTaskCreated(task, request);
        return toTaskResponse(task);
    }

    private void syncTreatmentArchiveReadiness(TreatmentTask task) {
        if (task.getVisitCaseId() == null) {
            return;
        }
        boolean hasUnfinishedTask = taskRepository.existsByVisitCaseIdAndStatusNotIn(task.getVisitCaseId(),
                ARCHIVE_TERMINAL_STATUSES);
        if (!hasUnfinishedTask) {
            archiveReadinessClient.markTreatmentCompleted(task);
        }
    }

    private void recordInboxIfNew(String eventId, Long aggregateId, String traceId) {
        recordInboxIfNew(eventId, aggregateId, traceId,
                "PaymentSucceededEvent", "treatment.apply-payment-succeeded");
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
                        "treatment.apply-payment-succeeded")
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "treatment.apply-refund-terminal"));
    }

    private java.util.Optional<TreatmentTask> refundTargetTask(ApplyRefundTerminalEventRequest request) {
        return taskRepository.findByChargeBillId(request.chargeBillId())
                .or(() -> request.paymentRecordId() == null
                        ? java.util.Optional.empty()
                        : taskRepository.findByPaymentRecordId(request.paymentRecordId()));
    }

    private TreatmentTaskType parseSupportedType(String businessType) {
        try {
            TreatmentTaskType taskType = TreatmentTaskType.valueOf(businessType);
            if (taskType == TreatmentTaskType.TREATMENT) {
                return taskType;
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported treatment payment type");
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported treatment payment type");
    }

    private String defaultItemName(TreatmentTaskType taskType) {
        return "处置项目";
    }

    private TreatmentTask requireTask(Long taskId) {
        return taskRepository.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void requireStatus(TreatmentTask task, TreatmentTaskStatus expected) {
        if (task.getStatus() != expected) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private Long staffId(CurrentUserInfo currentUser) {
        return currentUser == null ? null : currentUser.getStaffId();
    }

    private void requireTreatmentOperator(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if (!"TREATMENT".equals(role) && !"ADMIN".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only treatment staff can operate treatment tasks");
        }
    }

    private void requireDoctorOrAdmin(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if (!"DOCTOR".equals(role) && !"ADMIN".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only doctor can read visit treatment results");
        }
    }

    private void requireTreatmentEvidenceReadAccess(CurrentUserInfo currentUser, TreatmentTask task) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if ("TREATMENT".equals(role) || "ADMIN".equals(role)) {
            return;
        }
        if ("DOCTOR".equals(role)) {
            requireDoctorOwnsTreatmentTask(currentUser, task);
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "current role cannot read treatment evidence");
    }

    private void requireDoctorOwnsTreatmentTasks(CurrentUserInfo currentUser, List<TreatmentTask> tasks) {
        for (TreatmentTask task : tasks) {
            requireDoctorOwnsTreatmentTask(currentUser, task);
        }
    }

    private void requireDoctorOwnsTreatmentTask(CurrentUserInfo currentUser, TreatmentTask task) {
        Long staffId = staffId(currentUser);
        if (staffId == null || task.getDoctorStaffId() == null || !task.getDoctorStaffId().equals(staffId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "doctor can only read treatment results for own visit cases");
        }
    }

    private void publishTreatmentCompleted(TreatmentTask task, TreatmentExecutionRecord record) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("treatmentTaskId", task.getId());
        payload.put("taskType", task.getTaskType().name());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("registrationId", task.getRegistrationId());
        payload.put("patientId", task.getPatientId());
        payload.put("executionRecordId", record.getId());
        payload.put("executionSummary", task.getExecutionSummary());
        payload.put("completedAt", task.getCompletedAt().toString());
        outboxEventPublisher.publish("TreatmentCompletedEvent", "TreatmentTask", task.getId(),
                task.getVersion(), "treatment.completed.v1", payload);
        publishTreatmentCompletedNotification(task, record);
    }

    private void publishTreatmentCompletedNotification(TreatmentTask task, TreatmentExecutionRecord record) {
        String sourceEventId = "treatment-completed:" + task.getId() + ":" + record.getId();
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    sourceEventId,
                    "TreatmentCompletedEvent",
                    null,
                    null,
                    "treatment-service",
                    "TREATMENT_COMPLETED",
                    null,
                    null,
                    task.getDoctorStaffId(),
                    "DOCTOR",
                    null,
                    task.getVisitCaseId(),
                    "处置执行已完成",
                    task.getItemName() + " 已完成：" + task.getExecutionSummary(),
                    "INFO",
                    task.getTaskType().name(),
                    String.valueOf(task.getId()),
                    "treatment-completed:" + task.getId()), sourceEventId,
                    "notification:treatment-completed:" + task.getId());
        } catch (RuntimeException ex) {
            log.warn("Failed to publish treatment completion notification taskId={}", task.getId(), ex);
        }
    }

    private void publishTaskCreated(TreatmentTask task, ApplyPaymentSucceededEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("doctorStaffId", request.doctorStaffId());
        payload.put("doctorProfileId", request.doctorProfileId());
        payload.put("departmentId", request.departmentId());
        payload.put("departmentName", request.departmentName());
        payload.put("paidAmount", request.paidAmount());
        payload.put("paidAt", request.paidAt() == null ? null : request.paidAt().toString());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("TreatmentTaskCreatedEvent", "TreatmentTask", task.getId(),
                task.getVersion(), "treatment.task.created.v1", payload);
    }

    private void publishRefundCompleted(TreatmentTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("TreatmentRefundCompletedEvent", "TreatmentTask", task.getId(),
                task.getVersion(), "treatment.refund.completed.v1", payload);
    }

    private void publishRefundManualClosed(TreatmentTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("TreatmentRefundManualClosedEvent", "TreatmentTask", task.getId(),
                task.getVersion(), "treatment.refund.manual-closed.v1", payload);
    }

    private void publishRefundNotCompleted(TreatmentTask task, ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = taskPayload(task);
        payload.put("refundId", request.refundId());
        payload.put("refundStatus", request.status());
        payload.put("refundAmount", request.amount());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("TreatmentRefundNotCompletedEvent", "TreatmentTask", task.getId(),
                task.getVersion(), "treatment.refund.not-completed.v1", payload);
    }

    private Map<String, Object> taskPayload(TreatmentTask task) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("treatmentTaskId", task.getId());
        payload.put("taskId", task.getId());
        payload.put("taskNo", task.getTaskNo());
        payload.put("taskType", task.getTaskType().name());
        payload.put("status", task.getStatus().name());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("registrationId", task.getRegistrationId());
        payload.put("patientId", task.getPatientId());
        payload.put("doctorStaffId", task.getDoctorStaffId());
        payload.put("chargeBillId", task.getChargeBillId());
        payload.put("paymentRecordId", task.getPaymentRecordId());
        payload.put("itemId", task.getItemId());
        payload.put("itemName", task.getItemName());
        return payload;
    }

    private void publishTreatmentRecordCorrected(TreatmentTask task, TreatmentExecutionRecord oldRecord,
            TreatmentExecutionRecord newRecord) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("treatmentTaskId", task.getId());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("patientId", task.getPatientId());
        payload.put("oldExecutionRecordId", oldRecord.getId());
        payload.put("newExecutionRecordId", newRecord.getId());
        payload.put("reason", newRecord.getCorrectionReason());
        payload.put("correctedAt", newRecord.getRecordedAt().toString());
        outboxEventPublisher.publish("TreatmentExecutionRecordCorrectedEvent", "TreatmentExecutionRecord",
                newRecord.getId(), newRecord.getVersion(), "treatment.execution-record.corrected.v1", payload);
    }

    private void publishManualReviewResolved(TreatmentTask task, TreatmentManualReviewRecord record) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("treatmentTaskId", task.getId());
        payload.put("manualReviewRecordId", record.getId());
        payload.put("medicalOrderId", task.getMedicalOrderId());
        payload.put("visitCaseId", task.getVisitCaseId());
        payload.put("patientId", task.getPatientId());
        payload.put("resolution", record.getResolution());
        payload.put("reason", record.getReason());
        payload.put("financialReference", record.getFinancialReference());
        payload.put("allowArchive", record.getAllowArchive());
        payload.put("resolvedAt", record.getResolvedAt().toString());
        outboxEventPublisher.publish("TreatmentManualReviewResolvedEvent", "TreatmentManualReviewRecord",
                record.getId(), record.getVersion(), "treatment.manual-review.resolved.v1", payload);
    }

    private TreatmentTaskResponse toTaskResponse(TreatmentTask task) {
        return new TreatmentTaskResponse(task.getId(), task.getTaskNo(), task.getTaskType(), task.getStatus(),
                task.getMedicalOrderId(), task.getVisitCaseId(), task.getRegistrationId(), task.getPatientId(),
                patientServiceClient.patientName(task.getPatientId(), "treatment-task-" + task.getId()),
                task.getChargeBillId(), task.getPaymentRecordId(), task.getItemId(), task.getItemName(),
                task.getAcceptedAt(), task.getStartedAt(), task.getCompletedAt(), task.getExecutionSummary(),
                task.getVersion());
    }

    private TreatmentExecutionRecordResponse toRecordResponse(TreatmentExecutionRecord record) {
        return new TreatmentExecutionRecordResponse(record.getId(), record.getTaskId(), record.getExecutionContent(),
                record.getMaterialsUsed(), record.getOperatorStaffId(), record.getRecordStatus(),
                record.getCorrectedByRecordId(), record.getCorrectionReason(), record.getRecordedAt(),
                record.getVersion());
    }

    private TreatmentManualReviewResponse toManualReviewResponse(TreatmentManualReviewRecord record) {
        return new TreatmentManualReviewResponse(record.getId(), record.getTaskId(), record.getResolution(),
                record.getReason(), record.getFinancialReference(), record.getAllowArchive(),
                record.getResolvedByStaffId(), record.getResolvedAt(), record.getVersion());
    }
}

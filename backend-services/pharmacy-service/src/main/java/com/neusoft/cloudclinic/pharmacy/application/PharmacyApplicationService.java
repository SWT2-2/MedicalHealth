package com.neusoft.cloudclinic.pharmacy.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.notification.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseItem;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnRecord;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PrescriptionDispenseCancellation;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyInventoryItem;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPrescriptionPaidEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.BillingRefundResponse;
import com.neusoft.cloudclinic.pharmacy.dto.CancelDispenseResult;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompletePharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseItemRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseItemResponse;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseOrderResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyReturnResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryRequest;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PrepareDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.RequestPharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseOrderRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyReturnRecordRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PrescriptionDispenseCancellationRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyInventoryItemRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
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
public class PharmacyApplicationService {

    private static final Logger log = LoggerFactory.getLogger(PharmacyApplicationService.class);

    private static final List<DispenseStatus> ACTIVE_QUEUE_STATUSES = List.of(
            DispenseStatus.WAITING, DispenseStatus.PREPARING, DispenseStatus.PREPARED);
    private static final Set<DispenseStatus> ARCHIVE_TERMINAL_STATUSES = Set.of(
            DispenseStatus.DISPENSED, DispenseStatus.CANCELLED);

    private final DispenseOrderRepository dispenseOrderRepository;
    private final DispenseItemRepository dispenseItemRepository;
    private final PharmacyReturnRecordRepository returnRecordRepository;
    private final PrescriptionDispenseCancellationRepository cancellationRepository;
    private final PharmacyInventoryItemRepository inventoryRepository;
    private final InboxEventRepository inboxEventRepository;
    private final PharmacyOutboxEventPublisher outboxEventPublisher;
    private final PharmacyOutboxDispatcher outboxDispatcher;
    private final BillingServiceClient billingServiceClient;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;
    private final PatientServiceClient patientServiceClient;
    private final NotificationPublishClient notificationPublishClient;
    private final IdempotencyService idempotencyService;

    public PharmacyApplicationService(DispenseOrderRepository dispenseOrderRepository,
            DispenseItemRepository dispenseItemRepository, PharmacyReturnRecordRepository returnRecordRepository,
            PrescriptionDispenseCancellationRepository cancellationRepository,
            PharmacyInventoryItemRepository inventoryRepository, InboxEventRepository inboxEventRepository,
            PharmacyOutboxEventPublisher outboxEventPublisher,
            PharmacyOutboxDispatcher outboxDispatcher,
            BillingServiceClient billingServiceClient, MedicalRecordArchiveReadinessClient archiveReadinessClient,
            PatientServiceClient patientServiceClient,
            NotificationPublishClient notificationPublishClient, IdempotencyService idempotencyService) {
        this.dispenseOrderRepository = dispenseOrderRepository;
        this.dispenseItemRepository = dispenseItemRepository;
        this.returnRecordRepository = returnRecordRepository;
        this.cancellationRepository = cancellationRepository;
        this.inventoryRepository = inventoryRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.outboxDispatcher = outboxDispatcher;
        this.billingServiceClient = billingServiceClient;
        this.archiveReadinessClient = archiveReadinessClient;
        this.patientServiceClient = patientServiceClient;
        this.notificationPublishClient = notificationPublishClient;
        this.idempotencyService = idempotencyService;
    }

    @Transactional
    public DispenseOrderResponse applyPrescriptionPaid(ApplyPrescriptionPaidEventRequest request) {
        // Serialize with the refund-driven cancellation on the per-prescription state row before
        // reading the dispense order, so a delayed paid event cannot race a cancellation.
        PrescriptionDispenseCancellation state = lockDispenseState(request.prescriptionId(), null);
        recordInboxIfNew(request.eventId(), request.prescriptionId(), request.traceId(),
                "PrescriptionPaidEvent", "pharmacy.apply-prescription-paid");
        return dispenseOrderRepository.findByPrescriptionId(request.prescriptionId())
                .map(existing -> toResponse(existing, items(existing.getId())))
                .orElseGet(() -> {
                    if (PrescriptionDispenseCancellation.STATE_CANCELLED.equals(state.getState())) {
                        // The refund arrived before this (delayed) paid event: record the order as
                        // cancelled so the patient can never collect the refunded drugs.
                        return createWaitingOrder(request, DispenseStatus.CANCELLED);
                    }
                    return createWaitingOrder(request);
                });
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
        inbox.setSourceService(eventType.startsWith("Refund") ? "billing-service" : "prescription-service");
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
                        "pharmacy.apply-prescription-paid")
                || inboxEventRepository.existsByEventIdAndHandlerName(eventId,
                        "pharmacy.apply-refund-terminal"));
    }

    @Transactional(readOnly = true)
    public List<DispenseOrderResponse> queue(CurrentUserInfo currentUser, DispenseStatus status) {
        requirePharmacyOperator(currentUser);
        List<DispenseOrder> orders = status == null
                ? dispenseOrderRepository.findByStatusInOrderByCreatedAtAsc(ACTIVE_QUEUE_STATUSES)
                : dispenseOrderRepository.findByStatusOrderByCreatedAtAsc(status);
        return orders.stream().map(order -> toResponse(order, items(order.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public DispenseOrderResponse getOrder(CurrentUserInfo currentUser, Long orderId) {
        requirePharmacyOperator(currentUser);
        DispenseOrder order = requireOrder(orderId);
        return toResponse(order, items(order.getId()));
    }

    @Transactional(readOnly = true)
    public List<DispenseOrderResponse> listMine(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return dispenseOrderRepository.findByPatientIdOrderByCreatedAtDesc(currentUser.getPatientId()).stream()
                .map(order -> toResponse(order, items(order.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PharmacyInventoryResponse> inventory(CurrentUserInfo currentUser, String status) {
        requirePharmacyOperator(currentUser);
        List<PharmacyInventoryItem> items = status == null || status.isBlank()
                ? inventoryRepository.findAll()
                : inventoryRepository.findByStatusOrderByDrugNameAsc(status);
        return items.stream().map(this::toInventoryResponse).toList();
    }

    @Transactional
    public PharmacyInventoryResponse createInventory(CurrentUserInfo currentUser, PharmacyInventoryRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_INVENTORY_CREATE",
                "drug:" + request.drugId(), request, PharmacyInventoryResponse.class,
                () -> createInventory(currentUser, request));
    }

    @Transactional
    public PharmacyInventoryResponse createInventory(CurrentUserInfo currentUser, PharmacyInventoryRequest request) {
        requirePharmacyOperator(currentUser);
        inventoryRepository.findByDrugId(request.drugId()).ifPresent(existing -> {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "inventory already exists for drug " + request.drugId());
        });
        PharmacyInventoryItem item = new PharmacyInventoryItem();
        applyInventory(item, request);
        return toInventoryResponse(inventoryRepository.save(item));
    }

    @Transactional
    public PharmacyInventoryResponse updateInventory(CurrentUserInfo currentUser, Long inventoryId,
            PharmacyInventoryRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_INVENTORY_UPDATE",
                "inventory:" + inventoryId, request, PharmacyInventoryResponse.class,
                () -> updateInventory(currentUser, inventoryId, request));
    }

    @Transactional
    public PharmacyInventoryResponse updateInventory(CurrentUserInfo currentUser, Long inventoryId,
            PharmacyInventoryRequest request) {
        requirePharmacyOperator(currentUser);
        PharmacyInventoryItem item = inventoryRepository.findByIdForUpdate(inventoryId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!java.util.Objects.equals(item.getDrugId(), request.drugId())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "库存记录的药品不可变更，请删除后按新药品重建库存");
        }
        applyInventory(item, request);
        return toInventoryResponse(item);
    }

    @Transactional
    public PharmacyInventoryResponse disableInventory(CurrentUserInfo currentUser, Long inventoryId,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_INVENTORY_DISABLE",
                "inventory:" + inventoryId, Map.of("inventoryId", inventoryId), PharmacyInventoryResponse.class,
                () -> disableInventory(currentUser, inventoryId));
    }

    @Transactional
    public PharmacyInventoryResponse disableInventory(CurrentUserInfo currentUser, Long inventoryId) {
        requirePharmacyOperator(currentUser);
        PharmacyInventoryItem item = inventoryRepository.findByIdForUpdate(inventoryId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (safeQuantity(item.getLockedQuantity()) > 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "inventory has locked quantity and cannot be disabled");
        }
        item.setStatus("DISABLED");
        return toInventoryResponse(item);
    }

    @Transactional
    public DispenseOrderResponse prepare(Long orderId, CurrentUserInfo currentUser, PrepareDispenseRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_DISPENSE_PREPARE",
                "dispenseOrder:" + orderId, request, DispenseOrderResponse.class,
                () -> prepare(orderId, currentUser, request));
    }

    @Transactional
    public DispenseOrderResponse prepare(Long orderId, CurrentUserInfo currentUser, PrepareDispenseRequest request) {
        requirePharmacyOperator(currentUser);
        DispenseOrder order = requireOrder(orderId);
        List<DispenseItem> orderItems = items(orderId);
        if (order.getStatus() == DispenseStatus.WAITING) {
            order.setStatus(DispenseStatus.PREPARING);
            lockInventory(orderItems);
        } else if (order.getStatus() != DispenseStatus.PREPARING) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "dispense order is not waiting or preparing");
        }
        order.setStatus(DispenseStatus.PREPARED);
        order.setPreparedByStaffId(staffId(currentUser));
        order.setPreparedAt(LocalDateTime.now());
        order.setRemarks(mergeRemarks(order.getRemarks(), request == null ? null : request.remarks()));
        return toResponse(order, orderItems);
    }

    @Transactional
    public DispenseOrderResponse complete(Long orderId, CurrentUserInfo currentUser, CompleteDispenseRequest request,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_DISPENSE_COMPLETE",
                "dispenseOrder:" + orderId, request, DispenseOrderResponse.class,
                () -> complete(orderId, currentUser, request));
    }

    @Transactional
    public DispenseOrderResponse complete(Long orderId, CurrentUserInfo currentUser, CompleteDispenseRequest request) {
        requirePharmacyOperator(currentUser);
        DispenseOrder order = requireOrder(orderId);
        if (order.getStatus() != DispenseStatus.PREPARED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "dispense order is not prepared");
        }
        order.setStatus(DispenseStatus.DISPENSED);
        order.setDispensedByStaffId(staffId(currentUser));
        order.setDispensedAt(LocalDateTime.now());
        order.setRemarks(mergeRemarks(order.getRemarks(), request == null ? null : request.remarks()));
        List<DispenseItem> orderItems = items(orderId);
        consumeLockedInventory(orderItems);
        publishDispenseCompleted(order, orderItems);
        syncDispenseArchiveReadiness(order);
        return toResponse(order, orderItems);
    }

    private DispenseOrderResponse createWaitingOrder(ApplyPrescriptionPaidEventRequest request) {
        return createWaitingOrder(request, DispenseStatus.WAITING);
    }

    private DispenseOrderResponse createWaitingOrder(ApplyPrescriptionPaidEventRequest request, DispenseStatus status) {
        DispenseOrder order = new DispenseOrder();
        order.setDispenseNo("DP" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        order.setStatus(status);
        order.setReturnStatus(PharmacyReturnStatus.NONE);
        order.setPrescriptionId(request.prescriptionId());
        order.setPrescriptionNo(request.prescriptionNo());
        order.setMedicalOrderId(request.medicalOrderId());
        order.setVisitCaseId(request.visitCaseId());
        order.setRegistrationId(request.registrationId());
        order.setPatientId(request.patientId());
        order.setDoctorStaffId(request.doctorStaffId());
        order.setDepartmentId(request.departmentId());
        order.setChargeBillId(request.chargeBillId());
        order.setPaymentRecordId(request.paymentRecordId());
        order.setPaidAmount(request.paidAmount());
        order.setPaidAt(request.paidAt() == null ? LocalDateTime.now() : request.paidAt());
        dispenseOrderRepository.save(order);

        List<DispenseItem> orderItems = request.items().stream()
                .map(item -> toItem(order.getId(), item))
                .toList();
        dispenseItemRepository.saveAll(orderItems);
        archiveReadinessClient.markDispensePending(order);
        if (order.getStatus() == DispenseStatus.CANCELLED) {
            syncDispenseArchiveReadiness(order);
        }
        return toResponse(order, orderItems);
    }

    @Transactional
    public PharmacyReturnResponse requestReturn(Long orderId, CurrentUserInfo currentUser,
            RequestPharmacyReturnRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_RETURN_REQUEST",
                "dispenseOrder:" + orderId, request, PharmacyReturnResponse.class,
                () -> requestReturn(orderId, currentUser, request));
    }

    @Transactional
    public PharmacyReturnResponse requestReturn(Long orderId, CurrentUserInfo currentUser,
            RequestPharmacyReturnRequest request) {
        requirePharmacyOperator(currentUser);
        DispenseOrder order = requireOrder(orderId);
        if (order.getStatus() != DispenseStatus.DISPENSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only dispensed orders can be returned");
        }
        PharmacyReturnStatus returnStatus = order.getReturnStatus();
        // A failed/rejected/manually closed return used to block every future attempt, so a patient
        // whose refund failed once could never get the medicine returned. Only an in-flight or
        // completed return is exclusive now.
        if (returnStatus != PharmacyReturnStatus.NONE
                && returnStatus != PharmacyReturnStatus.FAILED
                && returnStatus != PharmacyReturnStatus.REJECTED
                && returnStatus != PharmacyReturnStatus.MANUAL_CLOSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "return already exists");
        }
        PharmacyReturnRecord record = new PharmacyReturnRecord();
        record.setReturnNo("PR" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        record.setDispenseOrderId(order.getId());
        record.setPrescriptionId(order.getPrescriptionId());
        record.setPatientId(order.getPatientId());
        record.setChargeBillId(order.getChargeBillId());
        record.setPaymentRecordId(order.getPaymentRecordId());
        record.setReason(request.reason());
        record.setStatus(PharmacyReturnStatus.RETURN_REQUESTED);
        record.setRequestedByStaffId(staffId(currentUser));
        record.setRequestedAt(LocalDateTime.now());
        returnRecordRepository.save(record);
        BillingRefundResponse refund = billingServiceClient.applyRefund(order.getChargeBillId(), order.getPaidAmount(),
                request.reason(), String.valueOf(staffId(currentUser)), "PHARMACY_RETURN", record.getId(),
                "pharmacy-return-" + record.getId(), "pharmacy-return-" + record.getId());
        requireBillingRefundMatches(order, record, refund);
        record.setRefundRecordId(refund.id());
        order.setReturnStatus(PharmacyReturnStatus.RETURN_REQUESTED);
        publishPharmacyReturnRequested(order, record);
        return toReturnResponse(record);
    }

    @Transactional
    public PharmacyReturnResponse completeReturn(Long returnId, CurrentUserInfo currentUser,
            CompletePharmacyReturnRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "PHARMACY_RETURN_COMPLETE",
                "pharmacyReturn:" + returnId, request, PharmacyReturnResponse.class,
                () -> completeReturn(returnId, currentUser, request));
    }

    @Transactional
    public PharmacyReturnResponse completeReturn(Long returnId, CurrentUserInfo currentUser,
            CompletePharmacyReturnRequest request) {
        requirePharmacyOperator(currentUser);
        PharmacyReturnRecord record = returnRecordRepository.findById(returnId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (record.getStatus() != PharmacyReturnStatus.MANUAL_REQUIRED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pharmacy return completion is driven by billing refund terminal events");
        }
        DispenseOrder order = requireOrder(record.getDispenseOrderId());
        record.setStatus(PharmacyReturnStatus.RETURNED);
        record.setCompletedAt(LocalDateTime.now());
        record.setCompletedByStaffId(staffId(currentUser));
        order.setReturnStatus(PharmacyReturnStatus.RETURNED);
        restoreReturnedInventory(items(order.getId()));
        outboxEventPublisher.publish("PharmacyReturnCompletedManuallyEvent", "PharmacyReturnRecord",
                record.getId(), record.getVersion(), "pharmacy.return.completed-manually.v1",
                returnPayload(order, record));
        return toReturnResponse(record);
    }

    @Transactional
    public PharmacyReturnResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        if (!"PHARMACY_RETURN".equals(request.businessType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported pharmacy refund type");
        }
        if (isDuplicateEvent(request.eventId())) {
            return returnRecordRepository.findById(request.businessId())
                    .map(this::toReturnResponse)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        }
        recordInboxIfNew(request.eventId(), request.businessId(), request.traceId(),
                request.eventType(), "pharmacy.apply-refund-terminal");
        PharmacyReturnRecord record = returnRecordRepository.findById(request.businessId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return completeReturnFromRefundTerminal(record, request);
    }

    private PharmacyReturnResponse completeReturnFromRefundTerminal(PharmacyReturnRecord record,
            ApplyRefundTerminalEventRequest request) {
        PharmacyReturnStatus status = record.getStatus();
        // Billing only allows manual close after a FAILED refund, but the FAILED event is what put
        // this record into FAILED, so the previous guard dropped every manual-close event and the
        // return stayed stuck forever.
        boolean manualCloseAfterFailure = status == PharmacyReturnStatus.FAILED
                && "RefundManuallyClosedEvent".equals(request.eventType());
        if (status != PharmacyReturnStatus.RETURN_REQUESTED && !manualCloseAfterFailure) {
            return toReturnResponse(record);
        }
        DispenseOrder order = requireOrder(record.getDispenseOrderId());
        if (!order.getPatientId().equals(request.patientId())
                || !order.getChargeBillId().equals(request.chargeBillId())
                || !record.getId().equals(request.businessId())
                || !record.getRefundRecordId().equals(request.refundId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "refund event does not belong to pharmacy return");
        }
        if ("RefundSucceededEvent".equals(request.eventType())) {
            record.setStatus(PharmacyReturnStatus.RETURNED);
            record.setCompletedAt(LocalDateTime.now());
            order.setReturnStatus(PharmacyReturnStatus.RETURNED);
            restoreReturnedInventory(items(order.getId()));
            publishPharmacyReturnCompleted(order, record, request);
            return toReturnResponse(record);
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())) {
            record.setStatus(PharmacyReturnStatus.MANUAL_CLOSED);
            record.setCompletedAt(LocalDateTime.now());
            order.setReturnStatus(PharmacyReturnStatus.MANUAL_CLOSED);
            publishPharmacyReturnManualClosed(order, record, request);
            return toReturnResponse(record);
        }
        if ("RefundRejectedEvent".equals(request.eventType())) {
            record.setStatus(PharmacyReturnStatus.REJECTED);
            record.setCompletedAt(LocalDateTime.now());
            order.setReturnStatus(PharmacyReturnStatus.REJECTED);
            publishPharmacyReturnNotCompleted(order, record, request);
            return toReturnResponse(record);
        }
        if ("RefundFailedEvent".equals(request.eventType())) {
            record.setStatus(PharmacyReturnStatus.FAILED);
            record.setCompletedAt(LocalDateTime.now());
            order.setReturnStatus(PharmacyReturnStatus.FAILED);
            publishPharmacyReturnNotCompleted(order, record, request);
            return toReturnResponse(record);
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    @Transactional
    public CancelDispenseResult cancelDispenseForPrescription(Long prescriptionId, String reason,
            Long refundRecordId) {
        if (prescriptionId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "prescriptionId is required");
        }
        PrescriptionDispenseCancellation state = lockDispenseState(prescriptionId, reason);
        state.setState(PrescriptionDispenseCancellation.STATE_CANCELLED);
        state.setReason(reason);
        DispenseOrder order = dispenseOrderRepository.findByPrescriptionId(prescriptionId).orElse(null);
        if (order == null) {
            return new CancelDispenseResult(true, false, false, "NONE",
                    "处方已退费，未找到发药单；已记录取消标记，延迟到达的支付事件不会再创建发药单");
        }
        if (order.getStatus() == DispenseStatus.CANCELLED) {
            return new CancelDispenseResult(true, false, false, "CANCELLED", "发药单已取消");
        }
        if (order.getStatus() == DispenseStatus.DISPENSED) {
            return createManualReturnTask(order, reason, refundRecordId);
        }
        if (order.getStatus() == DispenseStatus.PREPARED) {
            releaseLockedInventory(items(order.getId()));
        }
        order.setStatus(DispenseStatus.CANCELLED);
        order.setRemarks(mergeRemarks(order.getRemarks(), "处方退费取消发药" + (reason == null || reason.isBlank()
                ? "" : "：" + reason.trim())));
        outboxEventPublisher.publish("DispenseCancelledEvent", "DispenseOrder", order.getId(),
                order.getVersion(), "pharmacy.dispense.cancelled.v1", orderPayload(order, items(order.getId())));
        syncDispenseArchiveReadiness(order);
        return new CancelDispenseResult(true, false, false, "CANCELLED", "发药单已取消");
    }

    private void syncDispenseArchiveReadiness(DispenseOrder order) {
        if (order.getVisitCaseId() == null) {
            return;
        }
        boolean hasUnfinishedOrder = dispenseOrderRepository.existsByVisitCaseIdAndStatusNotIn(
                order.getVisitCaseId(), ARCHIVE_TERMINAL_STATUSES);
        if (!hasUnfinishedOrder) {
            archiveReadinessClient.markDispenseCompleted(order);
        }
    }

    private PrescriptionDispenseCancellation lockDispenseState(Long prescriptionId, String reason) {
        cancellationRepository.ensureStateRow(prescriptionId, reason);
        return cancellationRepository.lockByPrescriptionId(prescriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR,
                        "dispense state row is missing for prescription " + prescriptionId));
    }

    private CancelDispenseResult createManualReturnTask(DispenseOrder order, String reason, Long refundRecordId) {
        PharmacyReturnRecord existing = returnRecordRepository
                .findByDispenseOrderIdOrderByCreatedAtDesc(order.getId()).stream().findFirst().orElse(null);
        if (existing == null) {
            PharmacyReturnRecord record = new PharmacyReturnRecord();
            record.setReturnNo("PR" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
            record.setDispenseOrderId(order.getId());
            record.setPrescriptionId(order.getPrescriptionId());
            record.setPatientId(order.getPatientId());
            record.setChargeBillId(order.getChargeBillId());
            record.setPaymentRecordId(order.getPaymentRecordId());
            record.setRefundRecordId(refundRecordId);
            record.setReason("处方已退费，需追回已发放药品" + (reason == null || reason.isBlank() ? "" : "：" + reason));
            record.setStatus(PharmacyReturnStatus.MANUAL_REQUIRED);
            record.setRequestedAt(LocalDateTime.now());
            returnRecordRepository.save(record);
            order.setReturnStatus(PharmacyReturnStatus.MANUAL_REQUIRED);
            outboxEventPublisher.publish("PharmacyReturnManualRequiredEvent", "PharmacyReturnRecord", record.getId(),
                    record.getVersion(), "pharmacy.return.manual-required.v1", returnPayload(order, record));
            return new CancelDispenseResult(false, true, true, "DISPENSED",
                    "药品已发放，已生成人工退药任务，请在药房退药列表处理");
        }
        return new CancelDispenseResult(false, true,
                existing.getStatus() == PharmacyReturnStatus.MANUAL_REQUIRED, "DISPENSED",
                "药品已发放，退药任务已存在：" + existing.getReturnNo());
    }

    @Transactional(readOnly = true)
    public List<PharmacyReturnResponse> listReturns(CurrentUserInfo currentUser, Long orderId) {
        requirePharmacyOperator(currentUser);
        requireOrder(orderId);
        return returnRecordRepository.findByDispenseOrderIdOrderByCreatedAtDesc(orderId).stream()
                .map(this::toReturnResponse).toList();
    }

    private DispenseOrder requireOrder(Long orderId) {
        return dispenseOrderRepository.findById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private List<DispenseItem> items(Long orderId) {
        return dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(orderId);
    }

    private DispenseItem toItem(Long orderId, DispenseItemRequest request) {
        DispenseItem item = new DispenseItem();
        item.setDispenseOrderId(orderId);
        item.setDrugId(request.drugId());
        item.setDrugName(request.drugName());
        item.setDosage(request.dosage());
        item.setUsageMethod(request.usageMethod());
        item.setFrequency(request.frequency());
        item.setDurationDays(request.durationDays());
        item.setQuantity(request.quantity());
        item.setUnitPrice(request.unitPrice());
        item.setAmount(request.amount() == null
                ? request.unitPrice().multiply(BigDecimal.valueOf(request.quantity()))
                : request.amount());
        item.setRemarks(request.remarks());
        return item;
    }

    private void lockInventory(List<DispenseItem> orderItems) {
        for (DispenseItem orderItem : sortedByDrugId(orderItems)) {
            PharmacyInventoryItem inventory = requireActiveInventory(orderItem);
            int available = safeQuantity(inventory.getStockQuantity()) - safeQuantity(inventory.getLockedQuantity());
            if (available < orderItem.getQuantity()) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "insufficient pharmacy inventory for " + orderItem.getDrugName());
            }
            inventory.setLockedQuantity(inventory.getLockedQuantity() + orderItem.getQuantity());
        }
    }

    private void releaseLockedInventory(List<DispenseItem> orderItems) {
        for (DispenseItem orderItem : sortedByDrugId(orderItems)) {
            inventoryRepository.findByDrugIdForUpdate(orderItem.getDrugId()).ifPresent(inventory ->
                    inventory.setLockedQuantity(
                            Math.max(0, safeQuantity(inventory.getLockedQuantity()) - orderItem.getQuantity())));
        }
    }

    private void consumeLockedInventory(List<DispenseItem> orderItems) {
        for (DispenseItem orderItem : sortedByDrugId(orderItems)) {
            int updated = inventoryRepository.consumeLockedStock(orderItem.getDrugId(),
                    safeQuantity(orderItem.getQuantity()));
            if (updated != 1) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pharmacy inventory is disabled or insufficient for " + orderItem.getDrugName());
            }
        }
    }

    private void restoreReturnedInventory(List<DispenseItem> orderItems) {
        for (DispenseItem orderItem : sortedByDrugId(orderItems)) {
            PharmacyInventoryItem inventory = inventoryRepository.findByDrugIdForUpdate(orderItem.getDrugId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT,
                            "pharmacy inventory missing for " + orderItem.getDrugName()));
            inventory.setStockQuantity(safeQuantity(inventory.getStockQuantity()) + orderItem.getQuantity());
        }
    }

    private PharmacyInventoryItem requireActiveInventory(DispenseItem orderItem) {
        PharmacyInventoryItem inventory = inventoryRepository.findByDrugIdForUpdate(orderItem.getDrugId())
                .orElseThrow(() -> new BusinessException(ErrorCode.STATE_CONFLICT,
                        "pharmacy inventory missing for " + orderItem.getDrugName()));
        if (!"ACTIVE".equalsIgnoreCase(inventory.getStatus())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "pharmacy inventory is disabled for " + orderItem.getDrugName());
        }
        return inventory;
    }

    private List<DispenseItem> sortedByDrugId(List<DispenseItem> orderItems) {
        return orderItems.stream()
                .sorted(Comparator.comparing(DispenseItem::getDrugId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private int safeQuantity(Integer quantity) {
        return quantity == null ? 0 : quantity;
    }

    private void applyInventory(PharmacyInventoryItem item, PharmacyInventoryRequest request) {
        int locked = safeQuantity(item.getLockedQuantity());
        int stock = request.stockQuantity() == null ? 0 : request.stockQuantity();
        String status = normalizeInventoryStatus(request.status());
        if (!"ACTIVE".equals(status) && locked > 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "inventory has locked quantity and cannot be disabled");
        }
        if (stock < locked) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "库存数量不能小于已锁定数量（" + locked + "），请先处理锁定的发药单");
        }
        item.setDrugId(request.drugId());
        item.setDrugName(request.drugName().trim());
        item.setStockQuantity(stock);
        // lockedQuantity is derived from prepared dispense orders; never accept it from the client.
        item.setLockedQuantity(locked);
        item.setUnit(request.unit() == null || request.unit().isBlank() ? "盒" : request.unit().trim());
        item.setAutoDispenseEnabled(!Boolean.FALSE.equals(request.autoDispenseEnabled()));
        item.setStatus(status);
    }

    private String normalizeInventoryStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return "ACTIVE";
        }
        String status = rawStatus.trim().toUpperCase();
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "inventory status must be ACTIVE or DISABLED");
        }
        return status;
    }

    private PharmacyInventoryResponse toInventoryResponse(PharmacyInventoryItem item) {
        int stock = item.getStockQuantity() == null ? 0 : item.getStockQuantity();
        int locked = item.getLockedQuantity() == null ? 0 : item.getLockedQuantity();
        return new PharmacyInventoryResponse(item.getId(), item.getDrugId(), item.getDrugName(), stock, locked,
                Math.max(0, stock - locked), item.getUnit(), item.getAutoDispenseEnabled(), item.getStatus(),
                item.getVersion());
    }

    private Long staffId(CurrentUserInfo currentUser) {
        return currentUser == null ? null : currentUser.getStaffId();
    }

    private void requirePharmacyOperator(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getActiveRole() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if (!"PHARMACY".equals(role) && !"ADMIN".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only pharmacy staff can operate pharmacy tasks");
        }
    }

    private String mergeRemarks(String existing, String next) {
        if (next == null || next.isBlank()) {
            return existing;
        }
        return existing == null || existing.isBlank() ? next : existing + "\n" + next;
    }

    private void publishDispenseCompleted(DispenseOrder order, List<DispenseItem> orderItems) {
        Map<String, Object> payload = orderPayload(order, orderItems);
        payload.put("dispensedAt", order.getDispensedAt().toString());
        outboxEventPublisher.publish("DispenseCompletedEvent", "DispenseOrder", order.getId(),
                order.getVersion(), "pharmacy.dispense.completed.v1", payload);
        publishDispenseCompletedNotification(order);
    }

    private void publishDispenseCompletedNotification(DispenseOrder order) {
        String sourceEventId = "dispense-completed:" + order.getId();
        try {
            notificationPublishClient.publish(new NotificationRequestedEventRequest(
                    sourceEventId,
                    "DispenseCompletedEvent",
                    null,
                    null,
                    "pharmacy-service",
                    "DISPENSE_COMPLETED",
                    null,
                    order.getPatientId(),
                    null,
                    "PATIENT",
                    order.getDepartmentId(),
                    order.getVisitCaseId(),
                    "药房已完成发药",
                    "处方 " + order.getPrescriptionNo() + " 已完成发药，可查看取药状态。",
                    "INFO",
                    "DISPENSE",
                    String.valueOf(order.getId()),
                    "dispense-completed:" + order.getId()), sourceEventId,
                    "notification:dispense-completed:" + order.getId());
        } catch (RuntimeException ex) {
            log.warn("Failed to publish dispense completion notification orderId={}", order.getId(), ex);
        }
    }

    private void publishPharmacyReturnRequested(DispenseOrder order, PharmacyReturnRecord record) {
        Map<String, Object> payload = returnPayload(order, record);
        outboxEventPublisher.publish("PharmacyReturnRequestedEvent", "PharmacyReturnRecord", record.getId(),
                record.getVersion(), "pharmacy.return.requested.v1", payload);
    }

    private void publishPharmacyReturnCompleted(DispenseOrder order, PharmacyReturnRecord record,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = returnPayload(order, record);
        payload.put("completedAt", record.getCompletedAt().toString());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PharmacyReturnCompletedEvent", "PharmacyReturnRecord", record.getId(),
                record.getVersion(), "pharmacy.return.completed.v1", payload);
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
    }

    private void publishPharmacyReturnManualClosed(DispenseOrder order, PharmacyReturnRecord record,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = returnPayload(order, record);
        payload.put("completedAt", record.getCompletedAt().toString());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PharmacyReturnManualClosedEvent", "PharmacyReturnRecord", record.getId(),
                record.getVersion(), "pharmacy.return.manual-closed.v1", payload);
    }

    private void publishPharmacyReturnNotCompleted(DispenseOrder order, PharmacyReturnRecord record,
            ApplyRefundTerminalEventRequest request) {
        Map<String, Object> payload = returnPayload(order, record);
        payload.put("refundStatus", request.status());
        payload.put("sourceEventId", request.eventId());
        outboxEventPublisher.publish("PharmacyReturnNotCompletedEvent", "PharmacyReturnRecord", record.getId(),
                record.getVersion(), "pharmacy.return.not-completed.v1", payload);
    }

    private void requireBillingRefundMatches(DispenseOrder order, PharmacyReturnRecord record,
            BillingRefundResponse refund) {
        if (refund == null
                || !order.getChargeBillId().equals(refund.chargeBillId())
                || !record.getId().equals(refund.businessId())
                || !"PHARMACY_RETURN".equals(refund.businessType())
                || !order.getPatientId().equals(refund.patientId())
                || refund.amount() == null
                || order.getPaidAmount() == null
                || refund.amount().compareTo(order.getPaidAmount()) != 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "billing refund does not match pharmacy return");
        }
    }

    private Map<String, Object> returnPayload(DispenseOrder order, PharmacyReturnRecord record) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("pharmacyReturnRecordId", record.getId());
        payload.put("returnNo", record.getReturnNo());
        payload.put("dispenseOrderId", order.getId());
        payload.put("prescriptionId", order.getPrescriptionId());
        payload.put("patientId", order.getPatientId());
        payload.put("chargeBillId", order.getChargeBillId());
        payload.put("paymentRecordId", order.getPaymentRecordId());
        payload.put("refundRecordId", record.getRefundRecordId());
        payload.put("status", record.getStatus().name());
        payload.put("reason", record.getReason());
        return payload;
    }

    private Map<String, Object> orderPayload(DispenseOrder order, List<DispenseItem> orderItems) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dispenseOrderId", order.getId());
        payload.put("dispenseNo", order.getDispenseNo());
        payload.put("prescriptionId", order.getPrescriptionId());
        payload.put("prescriptionNo", order.getPrescriptionNo());
        payload.put("medicalOrderId", order.getMedicalOrderId());
        payload.put("visitCaseId", order.getVisitCaseId());
        payload.put("registrationId", order.getRegistrationId());
        payload.put("patientId", order.getPatientId());
        payload.put("doctorStaffId", order.getDoctorStaffId());
        payload.put("departmentId", order.getDepartmentId());
        payload.put("chargeBillId", order.getChargeBillId());
        payload.put("paymentRecordId", order.getPaymentRecordId());
        payload.put("items", orderItems.stream().map(this::toItemResponse).toList());
        return payload;
    }

    private DispenseOrderResponse toResponse(DispenseOrder order, List<DispenseItem> orderItems) {
        String patientName = patientServiceClient.patientName(order.getPatientId(), null);
        return new DispenseOrderResponse(order.getId(), order.getDispenseNo(), order.getStatus(),
                order.getReturnStatus(),
                order.getPrescriptionId(), order.getPrescriptionNo(), order.getMedicalOrderId(),
                order.getVisitCaseId(), order.getRegistrationId(), order.getPatientId(), order.getDoctorStaffId(),
                order.getDepartmentId(), patientName, order.getChargeBillId(), order.getPaymentRecordId(),
                order.getPaidAmount(), order.getPaidAt(), order.getPreparedByStaffId(), order.getPreparedAt(),
                order.getDispensedByStaffId(), order.getDispensedAt(), order.getRemarks(), order.getVersion(),
                orderItems.stream().map(this::toItemResponse).toList());
    }

    private DispenseItemResponse toItemResponse(DispenseItem item) {
        return new DispenseItemResponse(item.getId(), item.getDrugId(), item.getDrugName(), item.getDosage(),
                item.getUsageMethod(), item.getFrequency(), item.getDurationDays(), item.getQuantity(),
                item.getUnitPrice(), item.getAmount(), item.getRemarks());
    }

    private PharmacyReturnResponse toReturnResponse(PharmacyReturnRecord record) {
        return new PharmacyReturnResponse(record.getId(), record.getReturnNo(), record.getDispenseOrderId(),
                record.getPrescriptionId(), record.getPatientId(), record.getChargeBillId(),
                record.getPaymentRecordId(), record.getRefundRecordId(), record.getReason(),
                record.getStatus(), record.getRequestedByStaffId(), record.getRequestedAt(),
                record.getCompletedByStaffId(), record.getCompletedAt(), record.getVersion());
    }
}

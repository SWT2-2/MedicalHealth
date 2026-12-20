package com.neusoft.cloudclinic.billing.application;

import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBill;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.ChargeItem;
import com.neusoft.cloudclinic.billing.domain.InvoiceRecord;
import com.neusoft.cloudclinic.billing.domain.InvoiceStatus;
import com.neusoft.cloudclinic.billing.domain.PaymentRecord;
import com.neusoft.cloudclinic.billing.domain.PaymentStatus;
import com.neusoft.cloudclinic.billing.domain.RefundRecord;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
import com.neusoft.cloudclinic.billing.domain.SettlementRecord;
import com.neusoft.cloudclinic.billing.domain.SettlementStatus;
import com.neusoft.cloudclinic.billing.dto.ApplyRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ApproveRefundRequest;
import com.neusoft.cloudclinic.billing.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.billing.dto.ChargeBillResponse;
import com.neusoft.cloudclinic.billing.dto.CloseRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementAdjustmentRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.billing.dto.CreateSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.ExportSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.InvoiceResponse;
import com.neusoft.cloudclinic.billing.dto.IssueInvoiceRequest;
import com.neusoft.cloudclinic.billing.dto.PayChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.PaymentResponse;
import com.neusoft.cloudclinic.billing.dto.RefundResponse;
import com.neusoft.cloudclinic.billing.dto.RejectRefundRequest;
import com.neusoft.cloudclinic.billing.dto.SettlementResponse;
import com.neusoft.cloudclinic.billing.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.billing.repository.ChargeBillRepository;
import com.neusoft.cloudclinic.billing.repository.ChargeItemRepository;
import com.neusoft.cloudclinic.billing.repository.InvoiceRecordRepository;
import com.neusoft.cloudclinic.billing.repository.PaymentRecordRepository;
import com.neusoft.cloudclinic.billing.repository.RefundRecordRepository;
import com.neusoft.cloudclinic.billing.repository.SettlementRecordRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BillingApplicationService {

    private static final String PHARMACY_SERVICE = "pharmacy-service";

    private final ChargeBillRepository chargeBillRepository;
    private final ChargeItemRepository chargeItemRepository;
    private final PaymentRecordRepository paymentRecordRepository;
    private final RefundRecordRepository refundRecordRepository;
    private final InvoiceRecordRepository invoiceRecordRepository;
    private final SettlementRecordRepository settlementRecordRepository;
    private final BillingOutboxEventPublisher outboxEventPublisher;
    private final BillingOutboxDispatcher outboxDispatcher;
    private final IdempotencyService idempotencyService;
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient;

    public BillingApplicationService(ChargeBillRepository chargeBillRepository,
            ChargeItemRepository chargeItemRepository, PaymentRecordRepository paymentRecordRepository,
            RefundRecordRepository refundRecordRepository, InvoiceRecordRepository invoiceRecordRepository,
            SettlementRecordRepository settlementRecordRepository,
            BillingOutboxEventPublisher outboxEventPublisher, BillingOutboxDispatcher outboxDispatcher,
            IdempotencyService idempotencyService, MedicalRecordArchiveReadinessClient archiveReadinessClient) {
        this.chargeBillRepository = chargeBillRepository;
        this.chargeItemRepository = chargeItemRepository;
        this.paymentRecordRepository = paymentRecordRepository;
        this.refundRecordRepository = refundRecordRepository;
        this.invoiceRecordRepository = invoiceRecordRepository;
        this.settlementRecordRepository = settlementRecordRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.outboxDispatcher = outboxDispatcher;
        this.idempotencyService = idempotencyService;
        this.archiveReadinessClient = archiveReadinessClient;
    }

    @Transactional
    public CreateChargeBillResult createChargeBill(CreateChargeBillRequest request, String sourceService) {
        BillingBusinessType businessType = parseBusinessType(request.businessType());
        return chargeBillRepository.findByBusinessTypeAndBusinessId(businessType, request.businessId())
                .map(existing -> new CreateChargeBillResult(existing.getId(), existing.getStatus().name(), false))
                .orElseGet(() -> createNewChargeBill(request, businessType, sourceService));
    }

    @Transactional
    public PaymentResponse pay(Long chargeBillId, PayChargeBillRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "BILLING_PAY", "chargeBill:" + chargeBillId,
                request, PaymentResponse.class, () -> {
                    ChargeBill bill = chargeBillRepository.findById(chargeBillId)
                            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
                    return payBill(bill, request);
                });
    }

    @Transactional(readOnly = true)
    public List<ChargeBillResponse> listForCurrentPatient(CurrentUserInfo currentUser) {
        return listChargeBills(currentUser, null, null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<ChargeBillResponse> listForCurrentPatient(CurrentUserInfo currentUser, Long patientId,
            ChargeBillStatus status, BillingBusinessType businessType, LocalDate dateFrom, LocalDate dateTo) {
        return listChargeBills(currentUser, patientId, null, status, businessType, dateFrom, dateTo);
    }

    /**
     * Read-only charge bill query. Cashiers/admins may query across patients, a doctor is restricted
     * to bills whose {@code doctorStaffId} is their own staff id, and a patient only sees own bills.
     * {@code patientId} / {@code visitCaseId} narrow the query without widening the caller's scope.
     */
    @Transactional(readOnly = true)
    public List<ChargeBillResponse> listChargeBills(CurrentUserInfo currentUser, Long patientId, Long visitCaseId,
            ChargeBillStatus status, BillingBusinessType businessType, LocalDate dateFrom, LocalDate dateTo) {
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "dateFrom must be before or equal dateTo");
        }
        if (isBillingOperator(currentUser)) {
            if (isUnfiltered(status, businessType, dateFrom, dateTo) && patientId == null && visitCaseId == null) {
                return chargeBillRepository.findAllByOrderByCreatedAtDesc().stream()
                        .map(this::toChargeBillResponse).toList();
            }
            return searchChargeBills(patientId, visitCaseId, null, status, businessType, dateFrom, dateTo);
        }
        if (isDoctor(currentUser)) {
            Long doctorStaffId = requireDoctorStaffId(currentUser);
            return searchChargeBills(patientId, visitCaseId, doctorStaffId, status, businessType, dateFrom,
                    dateTo);
        }
        Long currentPatientId = requirePatientId(currentUser);
        if (patientId != null && !currentPatientId.equals(patientId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (isUnfiltered(status, businessType, dateFrom, dateTo) && visitCaseId == null) {
            return chargeBillRepository.findByPatientIdOrderByCreatedAtDesc(currentPatientId).stream()
                    .map(this::toChargeBillResponse).toList();
        }
        return searchChargeBills(currentPatientId, visitCaseId, null, status, businessType, dateFrom, dateTo);
    }

    @Transactional(readOnly = true)
    public ChargeBillResponse getForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId) {
        if (isBillingOperator(currentUser)) {
            return get(chargeBillId);
        }
        Long patientId = requirePatientId(currentUser);
        ChargeBill bill = chargeBillRepository.findById(chargeBillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requirePatientOwnership(bill, patientId);
        return toChargeBillResponse(bill);
    }

    @Transactional
    public PaymentResponse payForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId,
            PayChargeBillRequest request, String idempotencyKey) {
        if (isBillingOperator(currentUser)) {
            return idempotencyService.execute(idempotencyKey, "BILLING_PAY", "chargeBill:" + chargeBillId
                    + ":operator:" + currentUser.getAccountId(), request, PaymentResponse.class, () -> {
                        ChargeBill bill = chargeBillRepository.findById(chargeBillId)
                                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
                        return payBill(bill, request);
                    });
        }
        Long patientId = requirePatientId(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_PAY", "chargeBill:" + chargeBillId
                + ":patient:" + patientId, request, PaymentResponse.class, () -> {
                    ChargeBill bill = chargeBillRepository.findById(chargeBillId)
                            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
                    requirePatientOwnership(bill, patientId);
                    return payBill(bill, request);
                });
    }

    @Transactional
    public CancelChargeBillResult cancelUnpaidChargeBill(Long chargeBillId, String reason) {
        ChargeBill bill = requireBill(chargeBillId);
        if (bill.getStatus() == ChargeBillStatus.CANCELLED) {
            return new CancelChargeBillResult(bill.getId(), bill.getStatus().name(), false);
        }
        if (bill.getStatus() != ChargeBillStatus.UNPAID) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only unpaid charge bills can be cancelled");
        }
        bill.setStatus(ChargeBillStatus.CANCELLED);
        publishChargeBillCancelled(bill, reason);
        syncPaymentArchiveReadiness(bill, null, null);
        return new CancelChargeBillResult(bill.getId(), bill.getStatus().name(), true);
    }

    private PaymentResponse payBill(ChargeBill bill, PayChargeBillRequest request) {
        if (bill.getStatus() == ChargeBillStatus.PAID) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (bill.getStatus() != ChargeBillStatus.UNPAID) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        PaymentRecord payment = new PaymentRecord();
        payment.setPaymentNo("PAY" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        payment.setChargeBillId(bill.getId());
        payment.setAmount(bill.getTotalAmount());
        payment.setPaymentMethod(request.paymentMethod());
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(LocalDateTime.now());
        payment.setOperatorSource(request.operatorSource());
        paymentRecordRepository.save(payment);

        bill.setStatus(ChargeBillStatus.PAID);
        bill.setPaidAmount(bill.getTotalAmount());
        bill.setPaidAt(payment.getPaidAt());
        publishPaymentSucceeded(bill, payment, request.traceId());
        syncPaymentArchiveReadiness(bill, payment.getId(), request.traceId());
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return new PaymentResponse(payment.getId(), payment.getPaymentNo(), bill.getId(), payment.getAmount(),
                payment.getStatus().name(), payment.getPaidAt());
    }

    private Long requirePatientId(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null
                || !"PATIENT".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return currentUser.getPatientId();
    }

    private String requireBillingOperator(CurrentUserInfo currentUser) {
        if (!isBillingOperator(currentUser)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return String.valueOf(currentUser.getAccountId());
    }

    private String safeOperatorId(String operatorId) {
        return operatorId == null || operatorId.isBlank() ? "system" : operatorId;
    }

    /**
     * Money is persisted as DECIMAL(12,2); normalise every inbound amount to that scale with
     * HALF_UP so stored bills, line items and refunds can never disagree by sub-cent rounding.
     */
    private BigDecimal normalizeAmount(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP);
    }

    private boolean isBillingOperator(CurrentUserInfo currentUser) {
        return currentUser != null && currentUser.getAccountId() != null
                && ("CASHIER".equals(currentUser.getActiveRole())
                || "ADMIN".equals(currentUser.getActiveRole()));
    }

    private boolean isDoctor(CurrentUserInfo currentUser) {
        return currentUser != null && "DOCTOR".equals(currentUser.getActiveRole());
    }

    private Long requireDoctorStaffId(CurrentUserInfo currentUser) {
        if (currentUser.getStaffId() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "doctor staff id is required to query charge bills");
        }
        return currentUser.getStaffId();
    }

    private void requirePatientOwnership(ChargeBill bill, Long currentPatientId) {
        if (!currentPatientId.equals(bill.getPatientId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public List<ChargeBillResponse> listByPatient(Long patientId) {
        return chargeBillRepository.findByPatientIdOrderByCreatedAtDesc(patientId).stream()
                .map(this::toChargeBillResponse).toList();
    }

    private List<ChargeBillResponse> searchChargeBills(Long patientId, Long visitCaseId, Long doctorStaffId,
            ChargeBillStatus status, BillingBusinessType businessType, LocalDate dateFrom, LocalDate dateTo) {
        LocalDateTime start = dateFrom == null ? null : dateFrom.atStartOfDay();
        LocalDateTime endExclusive = dateTo == null ? null : dateTo.plusDays(1).atStartOfDay();
        return chargeBillRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (patientId != null) {
                predicates.add(cb.equal(root.get("patientId"), patientId));
            }
            if (visitCaseId != null) {
                predicates.add(cb.equal(root.get("visitCaseId"), visitCaseId));
            }
            if (doctorStaffId != null) {
                predicates.add(cb.equal(root.get("doctorStaffId"), doctorStaffId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (businessType != null) {
                predicates.add(cb.equal(root.get("businessType"), businessType));
            }
            if (start != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            }
            if (endExclusive != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), endExclusive));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, Sort.by(Sort.Direction.DESC, "createdAt", "id")).stream()
                .map(this::toChargeBillResponse).toList();
    }

    private boolean isUnfiltered(ChargeBillStatus status, BillingBusinessType businessType,
            LocalDate dateFrom, LocalDate dateTo) {
        return status == null && businessType == null && dateFrom == null && dateTo == null;
    }

    @Transactional(readOnly = true)
    public ChargeBillResponse get(Long chargeBillId) {
        return toChargeBillResponse(chargeBillRepository.findById(chargeBillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND)));
    }

    @Transactional
    public RefundResponse applyRefund(Long chargeBillId, ApplyRefundRequest request) {
        ChargeBill bill = requireBill(chargeBillId);
        return applyRefundToBill(bill, request,
                resolveRefundAuthority(bill, request, null, safeOperatorId(null)));
    }

    @Transactional
    public RefundResponse applyRefund(Long chargeBillId, ApplyRefundRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPLY",
                "chargeBill:" + chargeBillId + ":service:" + safeOperatorId(null),
                request, RefundResponse.class, () -> {
                    ChargeBill bill = requireBill(chargeBillId);
                    return applyRefundToBill(bill, request,
                            resolveRefundAuthority(bill, request, null, safeOperatorId(null)));
                });
    }

    @Transactional
    public RefundResponse applyRefund(Long chargeBillId, ApplyRefundRequest request, String idempotencyKey,
            String callerService) {
        String operatorId = requireServiceOperator(callerService);
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPLY",
                "chargeBill:" + chargeBillId + ":service:" + operatorId,
                request, RefundResponse.class, () -> {
                    ChargeBill bill = requireBill(chargeBillId);
                    return applyRefundToBill(bill, request,
                            resolveRefundAuthority(bill, request, callerService, operatorId));
                });
    }

    @Transactional
    public RefundResponse applyRefundForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId,
            ApplyRefundRequest request) {
        if (isBillingOperator(currentUser)) {
            String operatorId = requireBillingOperator(currentUser);
            ChargeBill bill = requireBill(chargeBillId);
            return applyRefundToBill(bill, request,
                    resolveRefundAuthority(bill, request, null, operatorId));
        }
        Long patientId = requirePatientId(currentUser);
        ChargeBill bill = requireBill(chargeBillId);
        requirePatientOwnership(bill, patientId);
        ApplyRefundRequest safeRequest = patientInitiatedRefund(request);
        return applyRefundToBill(bill, safeRequest,
                resolveRefundAuthority(bill, safeRequest, null, null));
    }

    @Transactional
    public RefundResponse applyRefundForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId,
            ApplyRefundRequest request, String idempotencyKey) {
        if (isBillingOperator(currentUser)) {
            String operatorId = requireBillingOperator(currentUser);
            return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPLY",
                    "chargeBill:" + chargeBillId + ":operator:" + operatorId,
                    request, RefundResponse.class, () -> {
                        ChargeBill bill = requireBill(chargeBillId);
                        return applyRefundToBill(bill, request,
                                resolveRefundAuthority(bill, request, null, operatorId));
                    });
        }
        Long patientId = requirePatientId(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPLY",
                "chargeBill:" + chargeBillId + ":patient:" + patientId,
                request, RefundResponse.class, () -> {
                    ChargeBill bill = requireBill(chargeBillId);
                    requirePatientOwnership(bill, patientId);
                    ApplyRefundRequest safeRequest = patientInitiatedRefund(request);
                    return applyRefundToBill(bill, safeRequest,
                            resolveRefundAuthority(bill, safeRequest, null, null));
                });
    }

    @Transactional
    public RefundResponse approveRefund(Long refundId, ApproveRefundRequest request) {
        String operatorId = request == null ? null : request.operatorId();
        return approveRefundWithOperator(refundId, request, operatorId, true);
    }

    @Transactional
    public RefundResponse approveRefund(Long refundId, ApproveRefundRequest request, String idempotencyKey) {
        String operatorId = request == null ? null : request.operatorId();
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPROVE",
                "refund:" + refundId + ":operator:" + safeOperatorId(operatorId),
                request, RefundResponse.class,
                () -> approveRefundWithOperator(refundId, request, operatorId, true));
    }

    @Transactional
    public RefundResponse approveRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            ApproveRefundRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        return approveRefundWithOperator(refundId, request, operatorId, false);
    }

    @Transactional
    public RefundResponse approveRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            ApproveRefundRequest request, String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_APPROVE",
                "refund:" + refundId + ":operator:" + operatorId,
                request, RefundResponse.class,
                () -> approveRefundWithOperator(refundId, request, operatorId, false));
    }

    private RefundResponse approveRefundWithOperator(Long refundId, ApproveRefundRequest request, String operatorId,
            boolean preserveExistingOperatorWhenMissing) {
        RefundRecord refund = requireRefund(refundId);
        requireRefundPending(refund);
        ChargeBill bill = requireBill(refund.getChargeBillId());
        if (request != null && Boolean.TRUE.equals(request.simulateFailure())) {
            refund.setStatus(RefundStatus.FAILED);
            refund.setProcessedAt(LocalDateTime.now());
            refund.setOperatorId(operatorId);
            bill.setStatus(ChargeBillStatus.PAID);
            markRefundArchiveTerminal(bill);
            publishRefund("RefundFailedEvent", "billing.refund.failed.v1", refund, bill);
            AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
            return toRefundResponse(refund);
        }
        refund.setStatus(RefundStatus.SUCCEEDED);
        refund.setProcessedAt(LocalDateTime.now());
        if (!preserveExistingOperatorWhenMissing || operatorId != null) {
            refund.setOperatorId(operatorId);
        }
        bill.setRefundedAmount(bill.getRefundedAmount().add(refund.getAmount()));
        bill.setStatus(bill.getRefundedAmount().compareTo(bill.getPaidAmount()) >= 0
                ? ChargeBillStatus.REFUNDED : ChargeBillStatus.PAID);
        if (bill.getStatus() == ChargeBillStatus.REFUNDED) {
            voidIssuedInvoices(bill);
        }
        markRefundArchiveTerminal(bill);
        publishRefund("RefundSucceededEvent", "billing.refund.succeeded.v1", refund, bill);
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return toRefundResponse(refund);
    }

    @Transactional
    public RefundResponse rejectRefund(Long refundId, RejectRefundRequest request) {
        RejectRefundRequest safeRequest = requireRejectRefundRequest(request);
        return rejectRefundWithOperator(refundId, safeRequest, safeRequest.operatorId());
    }

    @Transactional
    public RefundResponse rejectRefund(Long refundId, RejectRefundRequest request, String idempotencyKey) {
        String operatorId = request == null ? null : request.operatorId();
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_REJECT",
                "refund:" + refundId + ":operator:" + safeOperatorId(operatorId),
                request, RefundResponse.class,
                () -> rejectRefundWithOperator(refundId, request, operatorId));
    }

    @Transactional
    public RefundResponse rejectRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            RejectRefundRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        return rejectRefundWithOperator(refundId, request, operatorId);
    }

    @Transactional
    public RefundResponse rejectRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            RejectRefundRequest request, String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_REJECT",
                "refund:" + refundId + ":operator:" + operatorId,
                request, RefundResponse.class,
                () -> rejectRefundWithOperator(refundId, request, operatorId));
    }

    private RefundResponse rejectRefundWithOperator(Long refundId, RejectRefundRequest request, String operatorId) {
        RejectRefundRequest safeRequest = requireRejectRefundRequest(request);
        RefundRecord refund = requireRefund(refundId);
        requireRefundPending(refund);
        ChargeBill bill = requireBill(refund.getChargeBillId());
        refund.setStatus(RefundStatus.REJECTED);
        refund.setRejectReason(safeRequest.rejectReason());
        refund.setOperatorId(operatorId);
        refund.setProcessedAt(LocalDateTime.now());
        bill.setStatus(ChargeBillStatus.PAID);
        markRefundArchiveTerminal(bill);
        publishRefund("RefundRejectedEvent", "billing.refund.rejected.v1", refund, bill);
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return toRefundResponse(refund);
    }

    @Transactional
    public RefundResponse closeFailedRefund(Long refundId, CloseRefundRequest request) {
        CloseRefundRequest safeRequest = requireCloseRefundRequest(request);
        return closeFailedRefundWithOperator(refundId, safeRequest, safeRequest.operatorId());
    }

    @Transactional
    public RefundResponse closeFailedRefund(Long refundId, CloseRefundRequest request, String idempotencyKey) {
        String operatorId = request == null ? null : request.operatorId();
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_MANUAL_CLOSE",
                "refund:" + refundId + ":operator:" + safeOperatorId(operatorId),
                request, RefundResponse.class,
                () -> closeFailedRefundWithOperator(refundId, request, operatorId));
    }

    @Transactional
    public RefundResponse closeFailedRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            CloseRefundRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        return closeFailedRefundWithOperator(refundId, request, operatorId);
    }

    @Transactional
    public RefundResponse closeFailedRefundForOperator(CurrentUserInfo currentUser, Long refundId,
            CloseRefundRequest request, String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_REFUND_MANUAL_CLOSE",
                "refund:" + refundId + ":operator:" + operatorId,
                request, RefundResponse.class,
                () -> closeFailedRefundWithOperator(refundId, request, operatorId));
    }

    private RefundResponse closeFailedRefundWithOperator(Long refundId, CloseRefundRequest request,
            String operatorId) {
        CloseRefundRequest safeRequest = requireCloseRefundRequest(request);
        RefundRecord refund = requireRefund(refundId);
        if (refund.getStatus() != RefundStatus.FAILED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only failed refunds can be manually closed");
        }
        ChargeBill bill = requireBill(refund.getChargeBillId());
        refund.setStatus(RefundStatus.MANUAL_CLOSED);
        refund.setManualCloseReason(safeRequest.reason());
        refund.setOperatorId(operatorId);
        refund.setAllowArchive(Boolean.TRUE.equals(safeRequest.allowArchive()));
        refund.setClosedAt(LocalDateTime.now());
        bill.setStatus(ChargeBillStatus.PAID);
        markRefundArchiveTerminal(bill);
        publishRefund("RefundManuallyClosedEvent", "billing.refund.manually-closed.v1", refund, bill);
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return toRefundResponse(refund);
    }

    private RejectRefundRequest requireRejectRefundRequest(RejectRefundRequest request) {
        if (request == null || request.rejectReason() == null || request.rejectReason().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "reject reason is required");
        }
        return request;
    }

    private CloseRefundRequest requireCloseRefundRequest(CloseRefundRequest request) {
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "manual close reason is required");
        }
        return request;
    }

    @Transactional(readOnly = true)
    public List<RefundResponse> listRefunds(Long chargeBillId) {
        return refundRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(chargeBillId).stream()
                .map(this::toRefundResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<RefundResponse> listRefundsForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId) {
        if (isBillingOperator(currentUser)) {
            return listRefunds(chargeBillId);
        }
        Long patientId = requirePatientId(currentUser);
        ChargeBill bill = requireBill(chargeBillId);
        requirePatientOwnership(bill, patientId);
        return refundRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(chargeBillId).stream()
                .map(this::toRefundResponse).toList();
    }

    @Transactional
    public InvoiceResponse issueInvoice(Long chargeBillId, IssueInvoiceRequest request) {
        // Row lock serializes concurrent issue attempts for the same bill, so the "existing issued
        // invoice" check below cannot be raced into two invoices.
        ChargeBill bill = chargeBillRepository.findByIdForUpdate(chargeBillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (bill.getStatus() != ChargeBillStatus.PAID) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only paid bills can be invoiced");
        }
        return invoiceRecordRepository.findFirstByChargeBillIdAndStatus(chargeBillId, InvoiceStatus.ISSUED)
                .map(this::toInvoiceResponse)
                .orElseGet(() -> createInvoice(bill));
    }

    @Transactional
    public InvoiceResponse issueInvoice(Long chargeBillId, IssueInvoiceRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "BILLING_INVOICE_ISSUE",
                "chargeBill:" + chargeBillId + ":operator:" + safeOperatorId(request == null ? null : request.operatorId()),
                request, InvoiceResponse.class, () -> issueInvoice(chargeBillId, request));
    }

    @Transactional
    public InvoiceResponse issueInvoiceForOperator(CurrentUserInfo currentUser, Long chargeBillId,
            IssueInvoiceRequest request) {
        requireBillingOperator(currentUser);
        return issueInvoice(chargeBillId, request);
    }

    @Transactional
    public InvoiceResponse issueInvoiceForOperator(CurrentUserInfo currentUser, Long chargeBillId,
            IssueInvoiceRequest request, String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_INVOICE_ISSUE",
                "chargeBill:" + chargeBillId + ":operator:" + operatorId,
                request, InvoiceResponse.class, () -> issueInvoice(chargeBillId, request));
    }

    @Transactional
    public InvoiceResponse reprintInvoice(Long invoiceId) {
        InvoiceRecord invoice = requireInvoice(invoiceId);
        if (invoice.getStatus() != InvoiceStatus.ISSUED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        invoice.setPrintedCount(invoice.getPrintedCount() + 1);
        invoice.setLastPrintedAt(LocalDateTime.now());
        return toInvoiceResponse(invoice);
    }

    @Transactional
    public InvoiceResponse reprintInvoice(Long invoiceId, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "BILLING_INVOICE_REPRINT",
                "invoice:" + invoiceId, Map.of("invoiceId", invoiceId), InvoiceResponse.class,
                () -> reprintInvoice(invoiceId));
    }

    @Transactional
    public InvoiceResponse reprintInvoiceForOperator(CurrentUserInfo currentUser, Long invoiceId) {
        requireBillingOperator(currentUser);
        return reprintInvoice(invoiceId);
    }

    @Transactional
    public InvoiceResponse reprintInvoiceForOperator(CurrentUserInfo currentUser, Long invoiceId,
            String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_INVOICE_REPRINT",
                "invoice:" + invoiceId + ":operator:" + operatorId,
                Map.of("invoiceId", invoiceId, "operatorId", operatorId), InvoiceResponse.class,
                () -> reprintInvoice(invoiceId));
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> listInvoices(Long chargeBillId) {
        return invoiceRecordRepository.findByChargeBillIdOrderByCreatedAtDesc(chargeBillId).stream()
                .map(this::toInvoiceResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> listInvoicesForOperator(CurrentUserInfo currentUser, Long chargeBillId) {
        requireBillingOperator(currentUser);
        return listInvoices(chargeBillId);
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> listInvoicesForCurrentPatient(CurrentUserInfo currentUser, Long chargeBillId) {
        if (isBillingOperator(currentUser)) {
            return listInvoices(chargeBillId);
        }
        Long patientId = requirePatientId(currentUser);
        ChargeBill bill = requireBill(chargeBillId);
        requirePatientOwnership(bill, patientId);
        return listInvoices(chargeBillId);
    }

    @Transactional
    public SettlementResponse createSettlement(CreateSettlementRequest request) {
        return settlementRecordRepository.findBySettlementDate(request.settlementDate())
                .map(this::refreshGeneratedSettlement)
                .orElseGet(() -> createNewSettlement(request.settlementDate()));
    }

    @Transactional
    public SettlementResponse createSettlement(CreateSettlementRequest request, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "BILLING_SETTLEMENT_CREATE",
                "settlementDate:" + request.settlementDate(),
                request, SettlementResponse.class, () -> createSettlement(request));
    }

    @Transactional
    public SettlementResponse createSettlementForOperator(CurrentUserInfo currentUser, CreateSettlementRequest request) {
        requireBillingOperator(currentUser);
        return createSettlement(request);
    }

    @Transactional
    public SettlementResponse createSettlementForOperator(CurrentUserInfo currentUser, CreateSettlementRequest request,
            String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_SETTLEMENT_CREATE",
                "settlementDate:" + request.settlementDate() + ":operator:" + operatorId,
                request, SettlementResponse.class, () -> createSettlement(request));
    }

    @Transactional
    public SettlementResponse confirmSettlement(Long settlementId, ConfirmSettlementRequest request) {
        String operatorId = request == null ? null : request.operatorId();
        return confirmSettlementWithOperator(settlementId, operatorId);
    }

    @Transactional
    public SettlementResponse confirmSettlement(Long settlementId, ConfirmSettlementRequest request,
            String idempotencyKey) {
        String operatorId = request == null ? null : request.operatorId();
        return idempotencyService.execute(idempotencyKey, "BILLING_SETTLEMENT_CONFIRM",
                "settlement:" + settlementId + ":operator:" + safeOperatorId(operatorId),
                request, SettlementResponse.class,
                () -> confirmSettlementWithOperator(settlementId, operatorId));
    }

    @Transactional
    public SettlementResponse confirmSettlementForOperator(CurrentUserInfo currentUser, Long settlementId,
            ConfirmSettlementRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        return confirmSettlementWithOperator(settlementId, operatorId);
    }

    @Transactional
    public SettlementResponse confirmSettlementForOperator(CurrentUserInfo currentUser, Long settlementId,
            ConfirmSettlementRequest request, String idempotencyKey) {
        String operatorId = requireBillingOperator(currentUser);
        return idempotencyService.execute(idempotencyKey, "BILLING_SETTLEMENT_CONFIRM",
                "settlement:" + settlementId + ":operator:" + operatorId,
                request, SettlementResponse.class,
                () -> confirmSettlementWithOperator(settlementId, operatorId));
    }

    @Transactional
    public SettlementResponse confirmSettlementAdjustmentForOperator(CurrentUserInfo currentUser, Long settlementId,
            ConfirmSettlementAdjustmentRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        SettlementRecord settlement = requireSettlement(settlementId);
        if (settlement.getStatus() != SettlementStatus.GENERATED
                && settlement.getStatus() != SettlementStatus.CONFIRMED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        settlement.setAdjustmentAmount(request.adjustmentAmount());
        settlement.setAdjustmentReason(request.reason());
        settlement.setAdjustmentConfirmedAt(LocalDateTime.now());
        settlement.setAdjustmentConfirmedBy(operatorId);
        publishSettlement("SettlementAdjustmentConfirmedEvent",
                "billing.settlement.adjustment-confirmed.v1", settlement);
        return toSettlementResponse(settlement);
    }

    @Transactional
    public SettlementResponse exportSettlementForOperator(CurrentUserInfo currentUser, Long settlementId,
            ExportSettlementRequest request) {
        String operatorId = requireBillingOperator(currentUser);
        SettlementRecord settlement = requireSettlement(settlementId);
        if (settlement.getStatus() != SettlementStatus.CONFIRMED
                && settlement.getStatus() != SettlementStatus.LOCKED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only confirmed settlements can be exported");
        }
        settlement.setExportedAt(LocalDateTime.now());
        settlement.setExportedBy(operatorId);
        settlement.setExportFormat(request == null || request.exportFormat() == null
                || request.exportFormat().isBlank() ? "CSV" : request.exportFormat().trim());
        settlement.setExportCount(settlement.getExportCount() + 1);
        publishSettlement("SettlementExportedEvent", "billing.settlement.exported.v1", settlement);
        return toSettlementResponse(settlement);
    }

    private SettlementResponse confirmSettlementWithOperator(Long settlementId, String operatorId) {
        SettlementRecord settlement = requireSettlement(settlementId);
        if (settlement.getStatus() != SettlementStatus.GENERATED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        settlement.setStatus(SettlementStatus.LOCKED);
        settlement.setConfirmedAt(LocalDateTime.now());
        settlement.setConfirmedBy(operatorId);
        publishSettlement("SettlementLockedEvent", "billing.settlement.locked.v1", settlement);
        return toSettlementResponse(settlement);
    }

    @Transactional(readOnly = true)
    public SettlementResponse getSettlement(Long settlementId) {
        return toSettlementResponse(requireSettlement(settlementId));
    }

    @Transactional(readOnly = true)
    public SettlementResponse getSettlementForOperator(CurrentUserInfo currentUser, Long settlementId) {
        requireBillingOperator(currentUser);
        return getSettlement(settlementId);
    }

    @Transactional(readOnly = true)
    public List<SettlementResponse> listSettlementsForOperator(CurrentUserInfo currentUser, LocalDate dateFrom,
            LocalDate dateTo, SettlementStatus status) {
        requireBillingOperator(currentUser);
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "dateFrom must be before or equal dateTo");
        }
        return settlementRecordRepository.search(dateFrom, dateTo, status).stream()
                .map(this::toSettlementResponse).toList();
    }

    private CreateChargeBillResult createNewChargeBill(CreateChargeBillRequest request,
            BillingBusinessType businessType, String sourceService) {
        BigDecimal amount = normalizeAmount(request.amount());
        ChargeBill bill = new ChargeBill();
        bill.setBillNo("BILL" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        bill.setBusinessType(businessType);
        bill.setBusinessId(request.businessId());
        bill.setPatientId(request.patientId());
        bill.setTotalAmount(amount);
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setRefundedAmount(BigDecimal.ZERO);
        bill.setStatus(ChargeBillStatus.UNPAID);
        bill.setSourceService(sourceService);
        bill.setMedicalOrderId(request.medicalOrderId());
        bill.setVisitCaseId(request.visitCaseId());
        bill.setRegistrationId(request.registrationId());
        bill.setItemId(request.itemId());
        bill.setItemName(request.itemName());
        bill.setDoctorStaffId(request.doctorStaffId());
        bill.setDoctorProfileId(request.doctorProfileId());
        bill.setDepartmentId(request.departmentId());
        bill.setDepartmentName(request.departmentName());
        chargeBillRepository.save(bill);
        if (bill.getVisitCaseId() != null) {
            archiveReadinessClient.markPaymentPending(bill, null);
        }

        ChargeItem item = new ChargeItem();
        item.setChargeBillId(bill.getId());
        item.setItemName(request.itemName());
        item.setUnitPrice(amount);
        item.setQuantity(BigDecimal.ONE);
        item.setAmount(amount);
        item.setBusinessSource(businessType.name());
        item.setRefundable(true);
        chargeItemRepository.save(item);

        publishChargeBillCreated(bill);
        return new CreateChargeBillResult(bill.getId(), bill.getStatus().name(), true);
    }

    private void syncPaymentArchiveReadiness(ChargeBill bill, Long paymentRecordId, String traceId) {
        if (bill.getVisitCaseId() == null) {
            return;
        }
        boolean hasUnpaidBill = chargeBillRepository.existsByVisitCaseIdAndStatus(bill.getVisitCaseId(),
                ChargeBillStatus.UNPAID);
        if (!hasUnpaidBill) {
            archiveReadinessClient.markPaymentCompleted(bill, paymentRecordId, traceId);
        }
    }

    private void markRefundArchiveTerminal(ChargeBill bill) {
        archiveReadinessClient.markRefundTerminal(bill, null);
        syncPaymentArchiveReadiness(bill, null, null);
    }

    private BillingBusinessType parseBusinessType(String businessType) {
        try {
            return BillingBusinessType.valueOf(businessType);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported billing business type");
        }
    }

    private ChargeBill requireBill(Long chargeBillId) {
        return chargeBillRepository.findById(chargeBillId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private RefundRecord requireRefund(Long refundId) {
        return refundRecordRepository.findById(refundId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private InvoiceRecord requireInvoice(Long invoiceId) {
        return invoiceRecordRepository.findById(invoiceId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private SettlementRecord requireSettlement(Long settlementId) {
        return settlementRecordRepository.findById(settlementId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private void requireRefundPending(RefundRecord refund) {
        if (refund.getStatus() != RefundStatus.APPLIED && refund.getStatus() != RefundStatus.PROCESSING) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    private RefundResponse applyRefundToBill(ChargeBill bill, ApplyRefundRequest request,
            RefundAuthority authority) {
        if (bill.getStatus() != ChargeBillStatus.PAID && bill.getStatus() != ChargeBillStatus.REFUNDING) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "only paid bills can be refunded");
        }
        refundRecordRepository.findFirstByChargeBillIdAndStatusIn(bill.getId(),
                        List.of(RefundStatus.APPLIED, RefundStatus.PROCESSING))
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "refund is already pending");
                });
        BigDecimal refundAmount = normalizeAmount(request.amount());
        BigDecimal remaining = bill.getPaidAmount().subtract(bill.getRefundedAmount());
        if (refundAmount.compareTo(remaining) > 0) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "refund amount exceeds remaining paid amount");
        }
        if (bill.getBusinessType() == BillingBusinessType.PRESCRIPTION
                && refundAmount.compareTo(remaining) != 0) {
            // A prescription is dispensed as a whole: partial refunds would leave the pharmacy return
            // flow unable to request the remaining amount. Force an all-or-nothing refund.
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "prescription refunds must refund the remaining paid amount in full");
        }
        PaymentRecord payment = paymentRecordRepository.findFirstByChargeBillIdOrderByPaidAtDesc(bill.getId())
                .orElse(null);
        RefundRecord refund = new RefundRecord();
        refund.setRefundNo("RF" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        refund.setChargeBillId(bill.getId());
        refund.setPaymentRecordId(payment == null ? null : payment.getId());
        refund.setBusinessType(authority.businessType());
        refund.setBusinessId(authority.businessId());
        refund.setPatientId(bill.getPatientId());
        refund.setAmount(refundAmount);
        refund.setReason(request.reason());
        refund.setOperatorId(authority.operatorId());
        refund.setStatus(RefundStatus.APPLIED);
        refund.setAppliedAt(LocalDateTime.now());
        refundRecordRepository.save(refund);
        bill.setStatus(ChargeBillStatus.REFUNDING);
        archiveReadinessClient.markRefundInProgress(bill, null);
        publishRefund("RefundAppliedEvent", "billing.refund.applied.v1", refund, bill);
        return toRefundResponse(refund);
    }

    private ApplyRefundRequest patientInitiatedRefund(ApplyRefundRequest request) {
        // A patient must never pick the downstream business type/id or impersonate a cashier.
        // The charge bill owns the authoritative business routing.
        return new ApplyRefundRequest(request.amount(), request.reason(), null, null, null);
    }

    private RefundAuthority resolveRefundAuthority(ChargeBill bill, ApplyRefundRequest request,
            String callerService, String operatorId) {
        BillingBusinessType requestedType = requestedBusinessType(request);
        Long requestedBusinessId = request == null ? null : request.businessId();
        if (isPharmacyPrescriptionReturn(callerService, bill, requestedType, requestedBusinessId)) {
            return new RefundAuthority(BillingBusinessType.PHARMACY_RETURN, requestedBusinessId, operatorId);
        }
        if (requestedType != null && requestedType != bill.getBusinessType()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "refund businessType must match the charge bill");
        }
        if (requestedBusinessId != null && !requestedBusinessId.equals(bill.getBusinessId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "refund businessId must match the charge bill");
        }
        return new RefundAuthority(bill.getBusinessType(), bill.getBusinessId(), operatorId);
    }

    private BillingBusinessType requestedBusinessType(ApplyRefundRequest request) {
        if (request == null || request.businessType() == null || request.businessType().isBlank()) {
            return null;
        }
        return parseBusinessType(request.businessType());
    }

    private boolean isPharmacyPrescriptionReturn(String callerService, ChargeBill bill,
            BillingBusinessType requestedType, Long requestedBusinessId) {
        // Pharmacy return is the only case where the request may route the refund away from the
        // bill's own business type: the pharmacy return record must receive the terminal event.
        return PHARMACY_SERVICE.equals(callerService)
                && bill.getBusinessType() == BillingBusinessType.PRESCRIPTION
                && requestedType == BillingBusinessType.PHARMACY_RETURN
                && requestedBusinessId != null;
    }

    private String requireServiceOperator(String callerService) {
        if (callerService == null || callerService.isBlank()) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }
        return callerService;
    }

    private record RefundAuthority(BillingBusinessType businessType, Long businessId, String operatorId) {
    }

    private void voidIssuedInvoices(ChargeBill bill) {
        List<InvoiceRecord> issuedInvoices = invoiceRecordRepository
                .findByChargeBillIdAndStatus(bill.getId(), InvoiceStatus.ISSUED);
        if (issuedInvoices.isEmpty()) {
            return;
        }
        issuedInvoices.forEach(invoice -> invoice.setStatus(InvoiceStatus.VOIDED));
        invoiceRecordRepository.saveAll(issuedInvoices);
    }

    private InvoiceResponse createInvoice(ChargeBill bill) {
        InvoiceRecord invoice = new InvoiceRecord();
        invoice.setInvoiceNo("INV" + UUID.randomUUID().toString().replace("-", "").substring(0, 22));
        invoice.setChargeBillId(bill.getId());
        invoice.setInvoiceAmount(bill.getTotalAmount());
        invoice.setStatus(InvoiceStatus.ISSUED);
        invoice.setIssuedAt(LocalDateTime.now());
        invoice.setPrintedCount(1);
        invoice.setLastPrintedAt(invoice.getIssuedAt());
        invoiceRecordRepository.save(invoice);
        return toInvoiceResponse(invoice);
    }

    private SettlementResponse createNewSettlement(LocalDate settlementDate) {
        SettlementRecord settlement = new SettlementRecord();
        settlement.setSettlementDate(settlementDate);
        applySettlementTotals(settlement, settlementDate);
        settlement.setStatus(SettlementStatus.GENERATED);
        settlementRecordRepository.save(settlement);
        publishSettlement("SettlementGeneratedEvent", "billing.settlement.generated.v1", settlement);
        return toSettlementResponse(settlement);
    }

    private SettlementResponse refreshGeneratedSettlement(SettlementRecord settlement) {
        if (settlement.getStatus() != SettlementStatus.GENERATED) {
            return toSettlementResponse(settlement);
        }
        applySettlementTotals(settlement, settlement.getSettlementDate());
        publishSettlement("SettlementRefreshedEvent", "billing.settlement.refreshed.v1", settlement);
        return toSettlementResponse(settlement);
    }

    private void applySettlementTotals(SettlementRecord settlement, LocalDate settlementDate) {
        LocalDateTime start = settlementDate.atStartOfDay();
        LocalDateTime end = settlementDate.plusDays(1).atStartOfDay();
        // [start, end) instead of BETWEEN: a payment/refund exactly at 00:00:00 used to be counted
        // in both the current and the next day. CANCELLED payments must not enter the daily totals.
        List<PaymentRecord> payments = paymentRecordRepository
                .findByStatusAndPaidAtGreaterThanEqualAndPaidAtLessThan(PaymentStatus.SUCCEEDED, start, end);
        List<RefundRecord> refunds = refundRecordRepository
                .findByStatusAndProcessedAtGreaterThanEqualAndProcessedAtLessThan(RefundStatus.SUCCEEDED, start, end);
        List<RefundRecord> manualClosedRefunds = refundRecordRepository
                .findByStatusAndClosedAtGreaterThanEqualAndClosedAtLessThan(RefundStatus.MANUAL_CLOSED, start, end);
        List<InvoiceRecord> invoices = invoiceRecordRepository.findByStatusAndIssuedAtBetween(
                InvoiceStatus.ISSUED, start, end);
        settlement.setTotalPaidAmount(payments.stream().map(PaymentRecord::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        settlement.setTotalRefundedAmount(refunds.stream().map(RefundRecord::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        settlement.setTotalManualClosedRefundAmount(manualClosedRefunds.stream().map(RefundRecord::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        settlement.setTotalInvoiceAmount(invoices.stream().map(InvoiceRecord::getInvoiceAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        settlement.setPaymentCount(payments.size());
        settlement.setRefundCount(refunds.size());
        settlement.setManualClosedRefundCount(manualClosedRefunds.size());
        settlement.setInvoiceCount(invoices.size());
    }

    private void publishChargeBillCreated(ChargeBill bill) {
        Map<String, Object> payload = billPayload(bill);
        payload.put("status", bill.getStatus().name());
        outboxEventPublisher.publish("ChargeBillCreatedEvent", "ChargeBill", bill.getId(), bill.getVersion(),
                "billing.charge-bill.created.v1", bill.getBusinessType().name(), payload);
    }

    private void publishChargeBillCancelled(ChargeBill bill, String reason) {
        outboxEventPublisher.publish("ChargeBillCancelledEvent", "ChargeBill", bill.getId(), bill.getVersion(),
                "billing.charge-bill.cancelled.v1", bill.getBusinessType().name(), Map.of(
                        "chargeBillId", bill.getId(),
                        "businessType", bill.getBusinessType().name(),
                        "businessId", bill.getBusinessId(),
                        "patientId", bill.getPatientId(),
                        "status", bill.getStatus().name(),
                        "reason", reason == null ? "" : reason));
    }

    private void publishPaymentSucceeded(ChargeBill bill, PaymentRecord payment, String traceId) {
        Map<String, Object> payload = billPayload(bill);
        payload.put("paymentRecordId", payment.getId());
        payload.put("amount", payment.getAmount());
        payload.put("paymentNo", payment.getPaymentNo());
        payload.put("paidAt", payment.getPaidAt().toString());
        payload.put("traceId", traceId);
        outboxEventPublisher.publish("PaymentSucceededEvent", "PaymentRecord", payment.getId(), payment.getVersion(),
                "billing.payment.succeeded.v1", bill.getBusinessType().name(), payload);
    }

    private Map<String, Object> billPayload(ChargeBill bill) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("chargeBillId", bill.getId());
        payload.put("businessType", bill.getBusinessType().name());
        payload.put("businessId", bill.getBusinessId());
        payload.put("patientId", bill.getPatientId());
        payload.put("amount", bill.getTotalAmount());
        payload.put("medicalOrderId", bill.getMedicalOrderId());
        payload.put("visitCaseId", bill.getVisitCaseId());
        payload.put("registrationId", bill.getRegistrationId());
        payload.put("itemId", bill.getItemId());
        payload.put("itemName", bill.getItemName());
        payload.put("doctorStaffId", bill.getDoctorStaffId());
        payload.put("doctorProfileId", bill.getDoctorProfileId());
        payload.put("departmentId", bill.getDepartmentId());
        payload.put("departmentName", bill.getDepartmentName());
        return payload;
    }

    private void publishRefund(String eventType, String routingKey, RefundRecord refund, ChargeBill bill) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("refundRecordId", refund.getId());
        payload.put("refundId", refund.getId());
        payload.put("refundNo", refund.getRefundNo());
        payload.put("chargeBillId", refund.getChargeBillId());
        payload.put("paymentRecordId", refund.getPaymentRecordId());
        payload.put("businessType", refund.getBusinessType().name());
        payload.put("businessId", refund.getBusinessId());
        payload.put("patientId", refund.getPatientId());
        payload.put("amount", refund.getAmount());
        payload.put("status", refund.getStatus().name());
        payload.put("billStatus", bill.getStatus().name());
        payload.put("sourceService", "billing-service");
        outboxEventPublisher.publish(eventType, "RefundRecord", refund.getId(), refund.getVersion(),
                routingKey, refund.getBusinessType().name(), payload);
    }

    private void publishSettlement(String eventType, String routingKey, SettlementRecord settlement) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("settlementId", settlement.getId());
        payload.put("settlementDate", settlement.getSettlementDate().toString());
        payload.put("totalPaidAmount", settlement.getTotalPaidAmount());
        payload.put("totalRefundedAmount", settlement.getTotalRefundedAmount());
        payload.put("totalManualClosedRefundAmount", settlement.getTotalManualClosedRefundAmount());
        payload.put("totalInvoiceAmount", settlement.getTotalInvoiceAmount());
        payload.put("adjustmentAmount", settlement.getAdjustmentAmount());
        payload.put("paymentCount", settlement.getPaymentCount());
        payload.put("refundCount", settlement.getRefundCount());
        payload.put("manualClosedRefundCount", settlement.getManualClosedRefundCount());
        payload.put("invoiceCount", settlement.getInvoiceCount());
        payload.put("confirmedBy", settlement.getConfirmedBy());
        payload.put("adjustmentConfirmedBy", settlement.getAdjustmentConfirmedBy());
        payload.put("adjustmentReason", settlement.getAdjustmentReason());
        payload.put("exportedBy", settlement.getExportedBy());
        payload.put("exportFormat", settlement.getExportFormat());
        payload.put("exportCount", settlement.getExportCount());
        payload.put("status", settlement.getStatus().name());
        outboxEventPublisher.publish(eventType, "SettlementRecord", settlement.getId(), settlement.getVersion(),
                routingKey, "SETTLEMENT", payload);
    }

    private ChargeBillResponse toChargeBillResponse(ChargeBill bill) {
        return new ChargeBillResponse(bill.getId(), bill.getBillNo(), bill.getBusinessType(), bill.getBusinessId(),
                bill.getPatientId(), bill.getTotalAmount(), bill.getPaidAmount(), bill.getRefundedAmount(),
                bill.getStatus(), bill.getPaidAt(), bill.getCreatedAt(), bill.getMedicalOrderId(),
                bill.getVisitCaseId(), bill.getRegistrationId(), bill.getItemId(), bill.getItemName(),
                bill.getDoctorStaffId(), bill.getDoctorProfileId(), bill.getDepartmentId(), bill.getDepartmentName(),
                bill.getVersion());
    }

    private RefundResponse toRefundResponse(RefundRecord refund) {
        return new RefundResponse(refund.getId(), refund.getRefundNo(), refund.getChargeBillId(),
                refund.getPaymentRecordId(), refund.getBusinessType(), refund.getBusinessId(),
                refund.getPatientId(), refund.getAmount(), refund.getStatus(), refund.getReason(),
                refund.getRejectReason(), refund.getManualCloseReason(), refund.getAllowArchive(),
                refund.getAppliedAt(), refund.getProcessedAt(), refund.getClosedAt(), refund.getVersion());
    }

    private InvoiceResponse toInvoiceResponse(InvoiceRecord invoice) {
        return new InvoiceResponse(invoice.getId(), invoice.getInvoiceNo(), invoice.getChargeBillId(),
                invoice.getStatus(), invoice.getIssuedAt(), invoice.getPrintedCount(),
                invoice.getLastPrintedAt(), invoice.getInvoiceAmount(), invoice.getVersion());
    }

    private SettlementResponse toSettlementResponse(SettlementRecord settlement) {
        return new SettlementResponse(settlement.getId(), settlement.getSettlementDate(),
                settlement.getTotalPaidAmount(), settlement.getTotalRefundedAmount(),
                settlement.getTotalManualClosedRefundAmount(), settlement.getTotalInvoiceAmount(),
                settlement.getAdjustmentAmount(), settlement.getPaymentCount(), settlement.getRefundCount(),
                settlement.getManualClosedRefundCount(), settlement.getInvoiceCount(),
                settlement.getStatus(), settlement.getConfirmedAt(), settlement.getConfirmedBy(),
                settlement.getAdjustmentConfirmedAt(), settlement.getAdjustmentConfirmedBy(),
                settlement.getAdjustmentReason(), settlement.getExportedAt(), settlement.getExportedBy(),
                settlement.getExportFormat(), settlement.getExportCount(), settlement.getVersion());
    }
}

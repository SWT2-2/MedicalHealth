package com.neusoft.cloudclinic.registration.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.common.transaction.AfterCommitExecutor;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.AiCreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.AiRegistrationResult;
import com.neusoft.cloudclinic.registration.dto.ApplyPaymentSucceededRequest;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundCommand;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.registration.dto.CatalogScheduleSnapshot;
import com.neusoft.cloudclinic.registration.dto.CancelRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CompleteRegistrationVisitRequest;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.registration.dto.CreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.QueueTicketResponse;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleCommand;
import com.neusoft.cloudclinic.registration.dto.RegistrationResponse;
import com.neusoft.cloudclinic.registration.dto.RefundResponse;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class RegistrationApplicationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationApplicationService.class);
    private static final int MAX_COMPENSATION_RETRIES = 6;

    private final RegistrationRepository registrationRepository;
    private final QueueTicketRepository queueTicketRepository;
    private final BillingServiceClient billingServiceClient;
    private final CatalogServiceClient catalogServiceClient;
    private final PatientServiceClient patientServiceClient;
    private final RegistrationOutboxEventPublisher outboxEventPublisher;
    private final RegistrationOutboxDispatcher outboxDispatcher;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public RegistrationApplicationService(RegistrationRepository registrationRepository,
            QueueTicketRepository queueTicketRepository, BillingServiceClient billingServiceClient,
            CatalogServiceClient catalogServiceClient, PatientServiceClient patientServiceClient,
            RegistrationOutboxEventPublisher outboxEventPublisher, RegistrationOutboxDispatcher outboxDispatcher,
            IdempotencyService idempotencyService, ObjectMapper objectMapper) {
        this.registrationRepository = registrationRepository;
        this.queueTicketRepository = queueTicketRepository;
        this.billingServiceClient = billingServiceClient;
        this.catalogServiceClient = catalogServiceClient;
        this.patientServiceClient = patientServiceClient;
        this.outboxEventPublisher = outboxEventPublisher;
        this.outboxDispatcher = outboxDispatcher;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public RegistrationResponse create(CurrentUserInfo currentUser, CreateRegistrationRequest request,
            String idempotencyKey) {
        Long patientId = resolveRegistrationPatientId(currentUser, request.patientId());
        return idempotencyService.execute(idempotencyKey, "REGISTRATION_CREATE", "patient:" + patientId,
                request, RegistrationResponse.class, () -> createRegistration(currentUser, request, patientId,
                        idempotencyKey));
    }

    private RegistrationResponse createRegistration(CurrentUserInfo currentUser, CreateRegistrationRequest request,
            Long patientId, String idempotencyKey) {
        String traceId = UUID.randomUUID().toString();
        if (registrationRepository.existsByPatientIdAndScheduleIdAndStatusNotIn(patientId, request.scheduleId(),
                List.of(RegistrationStatus.CANCELLED, RegistrationStatus.COMPLETED))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "该患者已存在当前排班的有效挂号，请勿重复挂号");
        }
        // A negative attempt reference identifies the reservation until a registration id exists,
        // so a failure after the remote decrement can return the slot in the catch block below.
        long reservationRef = -Math.abs(UUID.randomUUID().getMostSignificantBits() >>> 1);
        var reserveResult = catalogServiceClient.reserveSchedule(request.scheduleId(),
                new ReserveCatalogScheduleCommand(patientId, reservationRef, currentUser.getTenant()), traceId);
        if (!Boolean.TRUE.equals(reserveResult.reserved()) || reserveResult.schedule() == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, reserveResult.unavailableReason());
        }
        try {
            return persistRegistration(currentUser, request, patientId, idempotencyKey, traceId,
                    reserveResult.schedule());
        } catch (RuntimeException ex) {
            try {
                catalogServiceClient.releaseSchedule(request.scheduleId(), patientId, reservationRef,
                        UUID.randomUUID().toString());
            } catch (RuntimeException releaseFailure) {
                log.warn("Failed to compensate catalog reservation after registration failure scheduleId={} patientId={}",
                        request.scheduleId(), patientId, releaseFailure);
            }
            throw ex;
        }
    }

    private RegistrationResponse persistRegistration(CurrentUserInfo currentUser, CreateRegistrationRequest request,
            Long patientId, String idempotencyKey, String traceId, CatalogScheduleSnapshot schedule) {
        Registration registration = new Registration();
        registration.setRegistrationNo("REG" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        registration.setPatientId(patientId);
        registration.setPreConsultationSessionId(request.preConsultationSessionId());
        registration.setScheduleId(schedule.scheduleId());
        registration.setDepartmentId(schedule.departmentId());
        registration.setDepartmentName(schedule.departmentName());
        registration.setDoctorProfileId(schedule.doctorProfileId());
        registration.setDoctorStaffId(schedule.staffId());
        registration.setDoctorName(schedule.doctorName());
        registration.setDoctorTitle(request.doctorTitle());
        registration.setAppointmentDate(schedule.scheduleDate());
        registration.setTimeSlot(schedule.timeSlot());
        registration.setRegistrationFee(schedule.registrationFee());
        registration.setStatus(RegistrationStatus.WAIT_PAY_BILL_PENDING);
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registrationRepository.save(registration);
        publishRegistrationCreated(registration);

        var bill = billingServiceClient.createRegistrationBill(new CreateChargeBillCommand("REGISTRATION",
                registration.getId(), patientId, registration.getRegistrationFee(), "挂号费",
                null, null, null, null, null, null, null, null, "registration:" + registration.getId()), traceId);
        if (bill.chargeBillId() != null) {
            registration.setChargeBillId(bill.chargeBillId());
            registration.setStatus(RegistrationStatus.WAITING_PAYMENT);
            clearCompensation(registration);
        } else {
            markCompensation(registration, "CREATE_CHARGE_BILL", Map.of(
                    "registrationId", registration.getId(),
                    "patientId", patientId,
                    "amount", registration.getRegistrationFee(),
                    "idempotencyKey", idempotencyKey,
                    "billStatus", bill.status()));
        }
        patientServiceClient.bindPreConsultationToRegistration(registration.getPreConsultationSessionId(),
                registration.getId(), registration.getPatientId(), traceId);
        return toRegistrationResponse(registration);
    }

    /**
     * Internal AI registration entry point (Tool Calling).
     *
     * <p>Ordering is contract-critical: the pre-consultation bind-ability pre-check runs
     * <em>before</em> the schedule quota is reserved and before the registration bill exists, so a
     * rejected session leaves zero quota usage and zero bills behind.</p>
     */
    @Transactional
    public AiRegistrationResult createForAi(InternalActorEnvelope actor, AiCreateRegistrationRequest request,
            String idempotencyKey, String traceId) {
        if (request == null || request.scheduleId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "scheduleId is required");
        }
        Long patientId = resolveAiTargetPatientId(actor);
        String effectiveTraceId = ServiceTokenProvider.resolveTraceId(traceId);
        return idempotencyService.execute(idempotencyKey, "REGISTRATION_AI_CREATE",
                "patient:" + patientId + ":schedule:" + request.scheduleId() + ":session:"
                        + request.preConsultationSessionId(),
                request, AiRegistrationResult.class,
                () -> doCreateForAi(actor, request, patientId, idempotencyKey, effectiveTraceId));
    }

    private AiRegistrationResult doCreateForAi(InternalActorEnvelope actor, AiCreateRegistrationRequest request,
            Long patientId, String idempotencyKey, String traceId) {
        requirePreConsultationBindable(request.preConsultationSessionId(), patientId, traceId);
        if (registrationRepository.existsByPatientIdAndScheduleIdAndStatusNotIn(patientId, request.scheduleId(),
                List.of(RegistrationStatus.CANCELLED, RegistrationStatus.COMPLETED))) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "该患者已存在当前排班的有效挂号，请勿重复挂号");
        }
        long reservationRef = -Math.abs(UUID.randomUUID().getMostSignificantBits() >>> 1);
        var reserveResult = catalogServiceClient.reserveSchedule(request.scheduleId(),
                new ReserveCatalogScheduleCommand(patientId, reservationRef, actor == null ? null : actor.tenantId()),
                traceId);
        if (!Boolean.TRUE.equals(reserveResult.reserved()) || reserveResult.schedule() == null) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, reserveResult.unavailableReason());
        }
        Registration registration;
        try {
            registration = persistAiRegistration(actor, request, patientId, idempotencyKey, traceId,
                    reserveResult.schedule());
        } catch (RuntimeException ex) {
            // The slot was already decremented remotely; hand it back before the transaction rolls back.
            releaseReservationQuietly(request.scheduleId(), patientId, reservationRef);
            throw ex;
        }
        if (request.preConsultationSessionId() != null) {
            try {
                patientServiceClient.bindPreConsultationToRegistrationStrict(request.preConsultationSessionId(),
                        registration.getId(), patientId, traceId);
            } catch (RuntimeException bindFailure) {
                compensateFailedAiRegistration(registration, bindFailure, traceId);
            }
        }
        return toAiRegistrationResult(registration);
    }

    private Registration persistAiRegistration(InternalActorEnvelope actor, AiCreateRegistrationRequest request,
            Long patientId, String idempotencyKey, String traceId, CatalogScheduleSnapshot schedule) {
        Registration registration = new Registration();
        registration.setRegistrationNo("REG" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        registration.setPatientId(patientId);
        registration.setPreConsultationSessionId(request.preConsultationSessionId());
        registration.setScheduleId(schedule.scheduleId());
        registration.setDepartmentId(schedule.departmentId());
        registration.setDepartmentName(schedule.departmentName());
        registration.setDoctorProfileId(schedule.doctorProfileId());
        registration.setDoctorStaffId(schedule.staffId());
        registration.setDoctorName(schedule.doctorName());
        registration.setAppointmentDate(schedule.scheduleDate());
        registration.setTimeSlot(schedule.timeSlot());
        registration.setRegistrationFee(schedule.registrationFee());
        registration.setStatus(RegistrationStatus.WAIT_PAY_BILL_PENDING);
        registration.setPaymentStatus(RegistrationPaymentStatus.UNPAID);
        registrationRepository.save(registration);
        publishRegistrationCreated(registration);

        var bill = billingServiceClient.createRegistrationBill(new CreateChargeBillCommand("REGISTRATION",
                registration.getId(), patientId, registration.getRegistrationFee(), "挂号费",
                null, null, null, null, null, null, null, null, "registration:" + registration.getId()), traceId);
        if (bill.chargeBillId() != null) {
            registration.setChargeBillId(bill.chargeBillId());
            registration.setStatus(RegistrationStatus.WAITING_PAYMENT);
            clearCompensation(registration);
        } else {
            markCompensation(registration, "CREATE_CHARGE_BILL", Map.of(
                    "registrationId", registration.getId(),
                    "patientId", patientId,
                    "amount", registration.getRegistrationFee() == null ? BigDecimal.ZERO
                            : registration.getRegistrationFee(),
                    "idempotencyKey", idempotencyKey == null ? "" : idempotencyKey,
                    "billStatus", bill.status() == null ? "" : bill.status()));
        }
        return registration;
    }

    /**
     * Compensates a registration whose pre-consultation binding failed: the unpaid bill is
     * cancelled and the schedule quota is released. If the bill cancellation cannot complete the
     * registration keeps a retryable {@code CANCEL_UNPAID_CHARGE_BILL} compensation task (the
     * scheduler releases the quota once the bill is cancelled), so no dirty bill is left behind.
     */
    private void compensateFailedAiRegistration(Registration registration, RuntimeException bindFailure,
            String traceId) {
        String failureReason = "预问诊会话绑定失败，挂号已回滚："
                + (bindFailure.getMessage() == null ? bindFailure.getClass().getSimpleName()
                        : bindFailure.getMessage());
        boolean billCancelled = cancelUnpaidBillForAiCompensation(registration, traceId);
        registration.setCancelReason(failureReason);
        if (!billCancelled) {
            markCompensation(registration, "CANCEL_UNPAID_CHARGE_BILL", Map.of(
                    "registrationId", registration.getId(),
                    "chargeBillId", registration.getChargeBillId() == null ? 0L : registration.getChargeBillId(),
                    "cancelReason", failureReason,
                    "bindError", bindFailure.getClass().getSimpleName()));
            log.warn("AI registration binding failed and bill cancellation is pending registrationId={}",
                    registration.getId(), bindFailure);
            return;
        }
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
        registration.setCancelledAt(LocalDateTime.now());
        publishRegistrationCancelled(registration);
        // releaseScheduleQuota records a RELEASE_SCHEDULE_QUOTA compensation task when it fails.
        releaseScheduleQuota(registration);
        log.warn("AI registration rolled back after binding failure registrationId={} reason={}",
                registration.getId(), failureReason, bindFailure);
    }

    private boolean cancelUnpaidBillForAiCompensation(Registration registration, String traceId) {
        Long chargeBillId = registration.getChargeBillId();
        if (chargeBillId == null) {
            return true;
        }
        try {
            CancelChargeBillResult result = billingServiceClient.cancelUnpaidChargeBill(chargeBillId,
                    "预问诊会话绑定失败，回滚挂号费账单", traceId);
            return result != null && "CANCELLED".equals(result.status());
        } catch (RuntimeException ex) {
            log.warn("Failed to cancel unpaid bill during AI registration compensation chargeBillId={}",
                    chargeBillId, ex);
            return false;
        }
    }

    private void releaseReservationQuietly(Long scheduleId, Long patientId, long reservationRef) {
        try {
            catalogServiceClient.releaseSchedule(scheduleId, patientId, reservationRef,
                    UUID.randomUUID().toString());
        } catch (RuntimeException releaseFailure) {
            log.warn("Failed to compensate catalog reservation after AI registration failure scheduleId={} patientId={}",
                    scheduleId, patientId, releaseFailure);
        }
    }

    private void requirePreConsultationBindable(Long sessionId, Long patientId, String traceId) {
        if (sessionId == null) {
            return;
        }
        PatientServiceClient.PreConsultationBindableCheck check =
                patientServiceClient.validatePreConsultationBindable(sessionId, patientId, traceId);
        if (check == null || !check.bindable()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "预问诊会话不可绑定："
                    + (check == null || check.reason() == null ? "UNKNOWN" : check.reason()));
        }
    }

    private Long resolveAiTargetPatientId(InternalActorEnvelope actor) {
        if (actor == null || actor.role() == null || actor.role().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "缺少内部操作人身份信封（X-Actor-*）");
        }
        String role = actor.role().trim().toUpperCase(Locale.ROOT);
        if ("PATIENT".equals(role)) {
            if (actor.patientId() == null || !actor.patientId().equals(actor.targetPatientId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "患者只能为本人创建挂号");
            }
            return actor.patientId();
        }
        if ("ADMIN".equals(role)) {
            if (actor.targetPatientId() == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "管理员代挂号必须显式指定 targetPatientId");
            }
            return actor.targetPatientId();
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "当前角色不允许通过 AI 创建挂号");
    }

    private AiRegistrationResult toAiRegistrationResult(Registration registration) {
        return new AiRegistrationResult(registration.getId(), registration.getRegistrationNo(),
                registration.getStatus(), registration.getRegistrationFee(), registration.getChargeBillId());
    }

    @Transactional(readOnly = true)
    public List<RegistrationResponse> listMine(CurrentUserInfo currentUser) {
        return registrationRepository.findByPatientIdOrderByCreatedAtDesc(requirePatientId(currentUser))
                .stream().map(this::toRegistrationResponse).toList();
    }

    @Transactional
    public RegistrationResponse cancel(CurrentUserInfo currentUser, Long registrationId, CancelRegistrationRequest request,
            String idempotencyKey) {
        Long patientId = resolveCancelPatientId(currentUser, registrationId);
        return idempotencyService.execute(idempotencyKey, "REGISTRATION_CANCEL", "registration:" + registrationId
                + ":patient:" + patientId, request, RegistrationResponse.class,
                () -> cancelRegistration(patientId, registrationId, request));
    }

    private RegistrationResponse cancelRegistration(Long patientId, Long registrationId,
            CancelRegistrationRequest request) {
        Registration registration = requireOwnedRegistration(patientId, registrationId);
        if (registration.getStatus() == RegistrationStatus.CANCELLED || registration.getStatus() == RegistrationStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (visitAlreadyStarted(registration, registrationId)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "就诊已开始或已完成，无法直接退号，请走收费处人工退费流程");
        }
        if (registration.getPaymentStatus() != RegistrationPaymentStatus.PAID && registration.getChargeBillId() != null) {
            try {
                CancelChargeBillResult result = billingServiceClient.cancelUnpaidChargeBill(registration.getChargeBillId(),
                        request == null ? null : request.reason(), null);
                if (!"CANCELLED".equals(result.status())) {
                    markCompensation(registration, "CANCEL_UNPAID_CHARGE_BILL", Map.of(
                            "registrationId", registration.getId(),
                            "chargeBillId", registration.getChargeBillId(),
                            "cancelReason", request == null || request.reason() == null ? "" : request.reason(),
                            "billStatus", result.status()));
                    return toRegistrationResponse(registration);
                }
            } catch (BusinessException e) {
                throw e;
            } catch (RuntimeException e) {
                markCompensation(registration, "CANCEL_UNPAID_CHARGE_BILL", Map.of(
                        "registrationId", registration.getId(),
                        "chargeBillId", registration.getChargeBillId(),
                        "cancelReason", request == null || request.reason() == null ? "" : request.reason(),
                        "error", e.getClass().getSimpleName()));
                return toRegistrationResponse(registration);
            }
        }
        if (registration.getPaymentStatus() == RegistrationPaymentStatus.PAID) {
            RefundResponse refund = applyRegistrationRefund(registration, request);
            if (refund == null || refund.id() == null) {
                markCompensation(registration, "APPLY_PAID_REGISTRATION_REFUND", Map.of(
                        "registrationId", registration.getId(),
                        "chargeBillId", registration.getChargeBillId(),
                        "patientId", registration.getPatientId(),
                        "amount", registration.getRegistrationFee(),
                        "cancelReason", request == null || request.reason() == null ? "" : request.reason()));
                return toRegistrationResponse(registration);
            }
            registration.setPaymentStatus(RegistrationPaymentStatus.REFUNDING);
        } else {
            registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
        }
        registration.setStatus(RegistrationStatus.CANCELLED);
        registration.setCancelReason(request == null ? null : request.reason());
        registration.setCancelledAt(LocalDateTime.now());
        queueTicketRepository.findByRegistrationId(registrationId).ifPresent(ticket -> {
            ticket.setStatus(QueueTicketStatus.CANCELLED);
            publishQueueChanged(ticket, "QUEUE_CANCELLED");
        });
        publishRegistrationCancelled(registration);
        clearCompensation(registration);
        if (registration.getPaymentStatus() == RegistrationPaymentStatus.CANCELLED) {
            releaseScheduleQuota(registration);
        }
        return toRegistrationResponse(registration);
    }

    private RefundResponse applyRegistrationRefund(Registration registration, CancelRegistrationRequest request) {
        String reason = request == null || request.reason() == null || request.reason().isBlank()
                ? "患者取消已支付挂号，申请退号退费"
                : request.reason().trim();
        // A rejected/failed refund restores the registration to PAID and bumps its optimistic
        // version. Binding the idempotency key to that version lets a second cancellation create
        // a brand new APPLIED refund instead of replaying the terminal billing record.
        String refundKey = "registration-refund-" + registration.getId() + "-v" + registration.getVersion();
        try {
            return billingServiceClient.applyRefund(registration.getChargeBillId(),
                    new ApplyRefundCommand(registration.getRegistrationFee(), reason,
                            "registration-service", "REGISTRATION", registration.getId()),
                    refundKey, refundKey);
        } catch (RuntimeException e) {
            markCompensation(registration, "APPLY_PAID_REGISTRATION_REFUND", Map.of(
                    "registrationId", registration.getId(),
                    "chargeBillId", registration.getChargeBillId(),
                    "patientId", registration.getPatientId(),
                    "amount", registration.getRegistrationFee(),
                    "cancelReason", reason,
                    "error", e.getClass().getSimpleName()));
            return null;
        }
    }

    @Transactional
    public RegistrationResponse applyPaymentSucceeded(ApplyPaymentSucceededRequest request) {
        Registration registration = registrationRepository.findById(request.registrationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (registration.getStatus() == RegistrationStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        boolean alreadyApplied = registration.getPaymentStatus() == RegistrationPaymentStatus.PAID
                && registration.getQueueTicketId() != null;
        if (alreadyApplied) {
            return toRegistrationResponse(registration);
        }
        if (registration.getChargeBillId() != null && request.chargeBillId() != null
                && !registration.getChargeBillId().equals(request.chargeBillId())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "payment event does not belong to this registration");
        }
        if (registration.getQueueTicketId() == null) {
            QueueTicket ticket = new QueueTicket();
            ticket.setRegistrationId(registration.getId());
            ticket.setPatientId(registration.getPatientId());
            ticket.setDepartmentId(registration.getDepartmentId());
            ticket.setDoctorProfileId(registration.getDoctorProfileId());
            ticket.setAppointmentDate(registration.getAppointmentDate());
            // (doctor_profile_id, appointment_date, queue_no) is unique. A concurrent insert that
            // still collides fails the transaction and lets the outbox redeliver the event, which
            // recomputes the next free number instead of silently issuing a duplicate ticket.
            ticket.setQueueNo(queueTicketRepository.findMaxQueueNo(
                    registration.getDoctorProfileId(), registration.getAppointmentDate()) + 1);
            ticket.setStatus(QueueTicketStatus.WAITING);
            queueTicketRepository.save(ticket);
            registration.setQueueTicketId(ticket.getId());
            publishQueueChanged(ticket, "QUEUE_CREATED");
        }
        if (request.chargeBillId() != null) {
            registration.setChargeBillId(request.chargeBillId());
        }
        registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        registration.setStatus(RegistrationStatus.WAITING);
        publishRegistrationPaid(registration, request);
        AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
        return toRegistrationResponse(registration);
    }

    @Transactional
    public RegistrationResponse completeRegistrationVisit(CompleteRegistrationVisitRequest request) {
        Registration registration = registrationRepository.findById(request.registrationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (registration.getStatus() == RegistrationStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "已取消挂号不能完成就诊");
        }
        if (registration.getStatus() == RegistrationStatus.COMPLETED) {
            return toRegistrationResponse(registration);
        }
        registration.setStatus(RegistrationStatus.COMPLETED);
        if (registration.getPaymentStatus() == RegistrationPaymentStatus.UNPAID
                || registration.getPaymentStatus() == RegistrationPaymentStatus.PAID) {
            registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
        }
        queueTicketRepository.findByRegistrationId(registration.getId()).ifPresent(ticket -> {
            if (ticket.getStatus() != QueueTicketStatus.CANCELLED && ticket.getStatus() != QueueTicketStatus.DONE) {
                ticket.setStatus(QueueTicketStatus.DONE);
                ticket.setFinishedAt(LocalDateTime.now());
                publishQueueChanged(ticket, "VISIT_COMPLETED");
            }
        });
        publishRegistrationCompleted(registration, request);
        return toRegistrationResponse(registration);
    }

    @Transactional
    public RegistrationResponse applyRefundTerminal(ApplyRefundTerminalEventRequest request) {
        if (!"REGISTRATION".equals(request.businessType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported registration refund type");
        }
        Registration registration = registrationRepository.findById(request.businessId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (registration.getPatientId() == null || request.patientId() == null
                || !registration.getPatientId().equals(request.patientId())
                || registration.getChargeBillId() == null || request.chargeBillId() == null
                || !registration.getChargeBillId().equals(request.chargeBillId())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "refund event does not belong to registration");
        }
        if ("RefundSucceededEvent".equals(request.eventType())) {
            boolean visitCompleted = visitAlreadyStarted(registration, registration.getId());
            registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
            if (!visitCompleted) {
                registration.setStatus(RegistrationStatus.CANCELLED);
                queueTicketRepository.findByRegistrationId(registration.getId()).ifPresent(ticket -> {
                    ticket.setStatus(QueueTicketStatus.CANCELLED);
                    publishQueueChanged(ticket, "QUEUE_CANCELLED");
                });
            }
            clearCompensation(registration);
            if (!visitCompleted) {
                releaseScheduleQuota(registration);
            }
            return toRegistrationResponse(registration);
        }
        if ("RefundManuallyClosedEvent".equals(request.eventType())
                || "RefundRejectedEvent".equals(request.eventType())
                || "RefundFailedEvent".equals(request.eventType())) {
            registration.setPaymentStatus(RegistrationPaymentStatus.PAID);
            registration.setStatus(restoredStatusAfterUnsuccessfulRefund(registration));
            queueTicketRepository.findByRegistrationId(registration.getId()).ifPresent(ticket -> {
                if (ticket.getStatus() == QueueTicketStatus.CANCELLED) {
                    ticket.setStatus(QueueTicketStatus.WAITING);
                    publishQueueChanged(ticket, "QUEUE_RESTORED");
                }
            });
            clearCompensation(registration);
            return toRegistrationResponse(registration);
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "unsupported refund terminal event");
    }

    private RegistrationStatus restoredStatusAfterUnsuccessfulRefund(Registration registration) {
        return queueTicketRepository.findByRegistrationId(registration.getId())
                .map(ticket -> switch (ticket.getStatus()) {
                    case WAITING -> RegistrationStatus.WAITING;
                    case CALLED -> RegistrationStatus.CALLED;
                    case SKIPPED -> RegistrationStatus.SKIPPED;
                    case IN_CONSULTATION -> RegistrationStatus.IN_CONSULTATION;
                    case DONE -> RegistrationStatus.COMPLETED;
                    case CANCELLED -> RegistrationStatus.WAITING;
                })
                .orElse(RegistrationStatus.WAITING);
    }

    @Transactional
    public RegistrationResponse retryCompensation(Long registrationId) {
        Registration registration = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String compensationStatus = registration.getCompensationStatus();
        if (!"PENDING".equals(compensationStatus) && !"MANUAL_REQUIRED".equals(compensationStatus)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "registration has no pending compensation");
        }
        if ("MANUAL_REQUIRED".equals(compensationStatus)) {
            // Allow an operator to retry a compensation that was escalated to a manual task.
            registration.setCompensationStatus("PENDING");
            registration.setCompensationRetryCount(0);
            registration.setNextCompensationRetryAt(LocalDateTime.now());
            if ("REFUND_MANUAL_REQUIRED".equals(registration.getCompensationAction())) {
                registration.setCompensationAction("APPLY_PAID_REGISTRATION_REFUND");
            }
        }
        registration.setCompensationRetryCount((registration.getCompensationRetryCount() == null
                ? 0 : registration.getCompensationRetryCount()) + 1);
        if ("CREATE_CHARGE_BILL".equals(registration.getCompensationAction())) {
            var bill = billingServiceClient.createRegistrationBill(new CreateChargeBillCommand("REGISTRATION",
                    registration.getId(), registration.getPatientId(), registration.getRegistrationFee(), "挂号费",
                    null, null, null, null, null, null, null, null, "registration:" + registration.getId()),
                    UUID.randomUUID().toString());
            if (bill.chargeBillId() != null) {
                registration.setChargeBillId(bill.chargeBillId());
                registration.setStatus(RegistrationStatus.WAITING_PAYMENT);
                clearCompensation(registration);
            } else {
                registration.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            }
            return toRegistrationResponse(registration);
        }
        if ("RELEASE_SCHEDULE_QUOTA".equals(registration.getCompensationAction())) {
            releaseScheduleQuota(registration);
            return toRegistrationResponse(registration);
        }
        if ("APPLY_PAID_REGISTRATION_REFUND".equals(registration.getCompensationAction())) {
            int retryCount = registration.getCompensationRetryCount() == null
                    ? 0 : registration.getCompensationRetryCount();
            boolean visitFinished = visitAlreadyStarted(registration, registrationId);
            RefundResponse refund = applyRegistrationRefund(registration, compensationRefundRequest(registration));
            if (refund != null && refund.id() != null) {
                registration.setPaymentStatus(RegistrationPaymentStatus.REFUNDING);
                if (!visitFinished) {
                    registration.setStatus(RegistrationStatus.CANCELLED);
                    registration.setCancelledAt(LocalDateTime.now());
                    queueTicketRepository.findByRegistrationId(registrationId).ifPresent(ticket -> {
                        if (ticket.getStatus() != QueueTicketStatus.CANCELLED) {
                            ticket.setStatus(QueueTicketStatus.CANCELLED);
                            publishQueueChanged(ticket, "QUEUE_CANCELLED");
                        }
                    });
                    publishRegistrationCancelled(registration);
                }
                clearCompensation(registration);
            } else if (retryCount >= MAX_COMPENSATION_RETRIES) {
                // Repeating the same request forever cannot recover (e.g. an earlier attempt already
                // created the refund with a different reason). Escalate to a manual task.
                markManualIntervention(registration, "REFUND_MANUAL_REQUIRED", Map.of(
                        "registrationId", registration.getId(),
                        "chargeBillId", registration.getChargeBillId() == null ? 0L : registration.getChargeBillId(),
                        "retryCount", retryCount));
                log.warn("Registration refund compensation exhausted registrationId={}",
                        registration.getId());
            } else if (!"PENDING".equals(registration.getCompensationStatus())) {
                // applyRegistrationRefund re-marks the compensation on failure; make sure a plain
                // empty response still schedules the next attempt.
                markCompensation(registration, "APPLY_PAID_REGISTRATION_REFUND", Map.of(
                        "registrationId", registration.getId(),
                        "chargeBillId", registration.getChargeBillId() == null ? 0L : registration.getChargeBillId(),
                        "cancelReason", reasonForCompensation(registration)));
                registration.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            } else {
                registration.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            }
            return toRegistrationResponse(registration);
        }
        if ("CANCEL_UNPAID_CHARGE_BILL".equals(registration.getCompensationAction())) {
            CancelChargeBillResult result = billingServiceClient.cancelUnpaidChargeBill(registration.getChargeBillId(),
                    registration.getCancelReason(), UUID.randomUUID().toString());
            if ("CANCELLED".equals(result.status())) {
                registration.setStatus(RegistrationStatus.CANCELLED);
                registration.setPaymentStatus(RegistrationPaymentStatus.CANCELLED);
                registration.setCancelledAt(LocalDateTime.now());
                queueTicketRepository.findByRegistrationId(registrationId).ifPresent(ticket -> {
                    ticket.setStatus(QueueTicketStatus.CANCELLED);
                    publishQueueChanged(ticket, "QUEUE_CANCELLED");
                });
                publishRegistrationCancelled(registration);
                clearCompensation(registration);
                releaseScheduleQuota(registration);
            } else {
                registration.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
            }
            return toRegistrationResponse(registration);
        }
        throw new BusinessException(ErrorCode.STATE_CONFLICT, "unsupported compensation action");
    }

    @Transactional
    public int retryDueCompensations() {
        List<Registration> dueRegistrations = registrationRepository
                .findByCompensationStatusAndNextCompensationRetryAtBefore("PENDING",
                        LocalDateTime.now().plusNanos(1));
        int retried = 0;
        for (Registration registration : dueRegistrations) {
            try {
                retryCompensation(registration.getId());
                retried++;
            } catch (RuntimeException ex) {
                log.warn("Failed to retry registration compensation registrationId={}", registration.getId(), ex);
            }
        }
        return retried;
    }

    @Transactional(readOnly = true)
    public List<QueueTicketResponse> listQueue(CurrentUserInfo currentUser, Long doctorProfileId,
            LocalDate appointmentDate) {
        Long resolvedDoctorProfileId = resolveQueueDoctorProfileId(currentUser, doctorProfileId);
        requireQueueListAccess(currentUser, resolvedDoctorProfileId);
        List<QueueTicket> tickets = queueTicketRepository.findByDoctorProfileIdAndAppointmentDateOrderByQueueNoAsc(
                        resolvedDoctorProfileId, appointmentDate == null ? LocalDate.now() : appointmentDate)
                .stream().toList();
        tickets.forEach(ticket -> requireQueueTicketAccess(currentUser, ticket));
        return tickets.stream().map(this::toQueueTicketResponse).toList();
    }

    @Transactional
    public QueueTicketResponse callNext(CurrentUserInfo currentUser, Long doctorProfileId, LocalDate appointmentDate,
            String idempotencyKey) {
        Long resolvedDoctorProfileId = resolveQueueDoctorProfileId(currentUser, doctorProfileId);
        String businessDate = String.valueOf(appointmentDate == null ? LocalDate.now() : appointmentDate);
        return idempotencyService.execute(idempotencyKey, "QUEUE_CALL_NEXT",
                "doctor:" + resolvedDoctorProfileId + ":date:" + businessDate + ":operator:" + idempotencyPrincipal(currentUser),
                Map.of("doctorProfileId", resolvedDoctorProfileId, "appointmentDate", businessDate),
                QueueTicketResponse.class, () -> callNextTicket(currentUser, resolvedDoctorProfileId, appointmentDate));
    }

    private QueueTicketResponse callNextTicket(CurrentUserInfo currentUser, Long doctorProfileId,
            LocalDate appointmentDate) {
        requireQueueListAccess(currentUser, doctorProfileId);
        QueueTicket ticket = queueTicketRepository.findByDoctorProfileIdAndAppointmentDateAndStatusOrderByQueueNoAsc(
                        doctorProfileId, appointmentDate == null ? LocalDate.now() : appointmentDate,
                        QueueTicketStatus.WAITING)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireQueueTicketAccess(currentUser, ticket);
        return callTicket(ticket);
    }

    @Transactional
    public QueueTicketResponse call(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "QUEUE_CALL", "ticket:" + ticketId,
                Map.of("ticketId", ticketId, "operator", idempotencyPrincipal(currentUser)),
                QueueTicketResponse.class, () -> callTicketById(currentUser, ticketId));
    }

    private QueueTicketResponse callTicketById(CurrentUserInfo currentUser, Long ticketId) {
        QueueTicket ticket = queueTicketRepository.findById(ticketId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireQueueTicketAccess(currentUser, ticket);
        return callTicket(ticket);
    }

    @Transactional
    public QueueTicketResponse skip(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey) {
        return queueAction(currentUser, ticketId, idempotencyKey, "QUEUE_SKIP", this::skipTicket);
    }

    private QueueTicketResponse skipTicket(CurrentUserInfo currentUser, Long ticketId) {
        QueueTicket ticket = requireTicket(ticketId);
        requireQueueTicketAccess(currentUser, ticket);
        if (ticket.getStatus() != QueueTicketStatus.CALLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        ticket.setStatus(QueueTicketStatus.SKIPPED);
        registrationRepository.findById(ticket.getRegistrationId()).ifPresent(reg -> reg.setStatus(RegistrationStatus.SKIPPED));
        publishQueueChanged(ticket, "QUEUE_SKIPPED");
        return toQueueTicketResponse(ticket);
    }

    @Transactional
    public QueueTicketResponse recall(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey) {
        return queueAction(currentUser, ticketId, idempotencyKey, "QUEUE_RECALL", this::recallTicket);
    }

    private QueueTicketResponse recallTicket(CurrentUserInfo currentUser, Long ticketId) {
        QueueTicket ticket = requireTicket(ticketId);
        requireQueueTicketAccess(currentUser, ticket);
        if (ticket.getStatus() != QueueTicketStatus.SKIPPED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        return callTicket(ticket);
    }

    @Transactional
    public QueueTicketResponse accept(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey) {
        return queueAction(currentUser, ticketId, idempotencyKey, "QUEUE_ACCEPT", this::acceptTicket);
    }

    private QueueTicketResponse acceptTicket(CurrentUserInfo currentUser, Long ticketId) {
        QueueTicket ticket = requireTicket(ticketId);
        requireQueueTicketAccess(currentUser, ticket);
        if (ticket.getStatus() != QueueTicketStatus.CALLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        ticket.setStatus(QueueTicketStatus.IN_CONSULTATION);
        ticket.setAcceptedAt(LocalDateTime.now());
        registrationRepository.findById(ticket.getRegistrationId())
                .ifPresent(reg -> reg.setStatus(RegistrationStatus.IN_CONSULTATION));
        publishQueueChanged(ticket, "QUEUE_ACCEPTED");
        return toQueueTicketResponse(ticket);
    }

    @Transactional
    public QueueTicketResponse complete(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey) {
        return queueAction(currentUser, ticketId, idempotencyKey, "QUEUE_COMPLETE", this::completeTicket);
    }

    private QueueTicketResponse completeTicket(CurrentUserInfo currentUser, Long ticketId) {
        QueueTicket ticket = requireTicket(ticketId);
        requireQueueTicketAccess(currentUser, ticket);
        if (ticket.getStatus() != QueueTicketStatus.IN_CONSULTATION) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        ticket.setStatus(QueueTicketStatus.DONE);
        ticket.setFinishedAt(LocalDateTime.now());
        // The registration is only completed when the medical record archive event arrives; closing the
        // queue ticket must not mark the visit completed while the doctor is still writing the record.
        publishQueueChanged(ticket, "QUEUE_DONE");
        return toQueueTicketResponse(ticket);
    }

    private QueueTicketResponse queueAction(CurrentUserInfo currentUser, Long ticketId, String idempotencyKey,
            String action, QueueAction actionHandler) {
        return idempotencyService.execute(idempotencyKey, action,
                "ticket:" + ticketId + ":operator:" + idempotencyPrincipal(currentUser),
                Map.of("ticketId", ticketId, "operator", idempotencyPrincipal(currentUser)), QueueTicketResponse.class,
                () -> {
                    QueueTicketResponse response = actionHandler.apply(currentUser, ticketId);
                    AfterCommitExecutor.run(outboxDispatcher::dispatchNewEvents);
                    return response;
                });
    }

    private interface QueueAction {
        QueueTicketResponse apply(CurrentUserInfo currentUser, Long ticketId);
    }

    private QueueTicketResponse callTicket(QueueTicket ticket) {
        if (ticket.getStatus() != QueueTicketStatus.WAITING && ticket.getStatus() != QueueTicketStatus.SKIPPED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        requireCallableRegistration(ticket.getRegistrationId());
        ticket.setStatus(QueueTicketStatus.CALLED);
        ticket.setCalledAt(LocalDateTime.now());
        registrationRepository.findById(ticket.getRegistrationId()).ifPresent(reg -> reg.setStatus(RegistrationStatus.CALLED));
        publishQueueChanged(ticket, "QUEUE_CALLED");
        return toQueueTicketResponse(ticket);
    }

    private Registration requireCallableRegistration(Long registrationId) {
        Registration registration = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "registration not found"));
        if (registration.getStatus() == RegistrationStatus.CANCELLED
                || registration.getPaymentStatus() == RegistrationPaymentStatus.REFUNDING
                || registration.getPaymentStatus() == RegistrationPaymentStatus.REFUNDED
                || registration.getPaymentStatus() == RegistrationPaymentStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "registration is not callable");
        }
        return registration;
    }

    private QueueTicket requireTicket(Long ticketId) {
        return queueTicketRepository.findById(ticketId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private boolean visitAlreadyStarted(Registration registration, Long registrationId) {
        if (registration.getStatus() == RegistrationStatus.COMPLETED
                || registration.getStatus() == RegistrationStatus.IN_CONSULTATION
                || registration.getStatus() == RegistrationStatus.CALLED) {
            return true;
        }
        return queueTicketRepository.findByRegistrationId(registrationId)
                .map(ticket -> ticket.getStatus() == QueueTicketStatus.CALLED
                        || ticket.getStatus() == QueueTicketStatus.IN_CONSULTATION
                        || ticket.getStatus() == QueueTicketStatus.DONE)
                .orElse(false);
    }

    private void markManualIntervention(Registration registration, String action, Map<String, Object> context) {
        registration.setCompensationStatus("MANUAL_REQUIRED");
        registration.setCompensationAction(action);
        try {
            registration.setCompensationContext(objectMapper.writeValueAsString(context));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "failed to serialize compensation context");
        }
        registration.setNextCompensationRetryAt(null);
    }

    private String reasonForCompensation(Registration registration) {
        CancelRegistrationRequest request = compensationRefundRequest(registration);
        return request == null || request.reason() == null ? "" : request.reason();
    }

    private CancelRegistrationRequest compensationRefundRequest(Registration registration) {
        String reason = null;
        if (registration.getCompensationContext() != null) {
            try {
                var context = objectMapper.readTree(registration.getCompensationContext());
                var value = context.get("cancelReason");
                if (value != null && !value.isNull() && !value.asText().isBlank()) {
                    reason = value.asText();
                }
            } catch (JsonProcessingException ignored) {
                // Fall back to the default refund reason below.
            }
        }
        return reason == null ? null : new CancelRegistrationRequest(reason);
    }

    private void releaseScheduleQuota(Registration registration) {
        if (registration.getScheduleId() == null) {
            clearCompensation(registration);
            return;
        }
        try {
            catalogServiceClient.releaseSchedule(registration.getScheduleId(), registration.getPatientId(),
                    registration.getId(), UUID.randomUUID().toString());
            clearCompensation(registration);
        } catch (RuntimeException ex) {
            markCompensation(registration, "RELEASE_SCHEDULE_QUOTA", Map.of(
                    "registrationId", registration.getId(),
                    "scheduleId", registration.getScheduleId(),
                    "patientId", registration.getPatientId()));
            log.warn("Failed to release catalog quota registrationId={} scheduleId={}",
                    registration.getId(), registration.getScheduleId(), ex);
        }
    }

    private void markCompensation(Registration registration, String action, Map<String, Object> context) {
        registration.setCompensationStatus("PENDING");
        registration.setCompensationAction(action);
        try {
            registration.setCompensationContext(objectMapper.writeValueAsString(context));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "failed to serialize compensation context");
        }
        registration.setNextCompensationRetryAt(LocalDateTime.now().plusMinutes(10));
        if (registration.getCompensationRetryCount() == null) {
            registration.setCompensationRetryCount(0);
        }
    }

    private void clearCompensation(Registration registration) {
        registration.setCompensationStatus(null);
        registration.setCompensationAction(null);
        registration.setCompensationContext(null);
        registration.setNextCompensationRetryAt(null);
    }

    private Registration requireOwnedRegistration(Long patientId, Long registrationId) {
        Registration registration = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!patientId.equals(registration.getPatientId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return registration;
    }

    private Long requirePatientId(CurrentUserInfo currentUser) {
        if (currentUser == null || currentUser.getPatientId() == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        return currentUser.getPatientId();
    }

    private Long resolveRegistrationPatientId(CurrentUserInfo currentUser, Long requestedPatientId) {
        if (requestedPatientId != null) {
            requireCashierOrAdmin(currentUser);
            return requestedPatientId;
        }
        return requirePatientId(currentUser);
    }

    private Long resolveCancelPatientId(CurrentUserInfo currentUser, Long registrationId) {
        if (isCashierOrAdmin(currentUser)) {
            return registrationRepository.findById(registrationId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))
                    .getPatientId();
        }
        return requirePatientId(currentUser);
    }

    private void requireCashierOrAdmin(CurrentUserInfo currentUser) {
        if (!isCashierOrAdmin(currentUser)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private Long resolveQueueDoctorProfileId(CurrentUserInfo currentUser, Long doctorProfileId) {
        if (doctorProfileId != null) {
            return doctorProfileId;
        }
        if (currentUser != null && "DOCTOR".equals(currentUser.getActiveRole()) && currentUser.getProfileId() != null) {
            return currentUser.getProfileId();
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "doctorProfileId is required");
    }

    private boolean isCashierOrAdmin(CurrentUserInfo currentUser) {
        return currentUser != null
                && ("CASHIER".equals(currentUser.getActiveRole()) || "ADMIN".equals(currentUser.getActiveRole()));
    }

    private String idempotencyPrincipal(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            return "anonymous";
        }
        return currentUser.getActiveRole() + ":" + currentUser.getAccountId() + ":" + currentUser.getPatientId()
                + ":" + currentUser.getStaffId() + ":" + currentUser.getProfileId() + ":"
                + currentUser.getDepartmentId();
    }

    private void requireQueueListAccess(CurrentUserInfo currentUser, Long doctorProfileId) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole())
                && currentUser.getProfileId() != null
                && currentUser.getProfileId().equals(doctorProfileId)) {
            return;
        }
        if ("NURSE".equals(currentUser.getActiveRole()) && currentUser.getDepartmentId() != null) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private void requireQueueTicketAccess(CurrentUserInfo currentUser, QueueTicket ticket) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if ("ADMIN".equals(currentUser.getActiveRole())) {
            return;
        }
        if ("DOCTOR".equals(currentUser.getActiveRole())
                && currentUser.getProfileId() != null
                && currentUser.getProfileId().equals(ticket.getDoctorProfileId())) {
            return;
        }
        if ("NURSE".equals(currentUser.getActiveRole())
                && currentUser.getDepartmentId() != null
                && currentUser.getDepartmentId().equals(ticket.getDepartmentId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private RegistrationResponse toRegistrationResponse(Registration registration) {
        return new RegistrationResponse(registration.getId(), registration.getRegistrationNo(), registration.getPatientId(),
                registration.getPreConsultationSessionId(), registration.getScheduleId(), registration.getDepartmentId(),
                registration.getDepartmentName(), registration.getDoctorProfileId(), registration.getDoctorStaffId(),
                registration.getDoctorName(), registration.getDoctorTitle(), registration.getAppointmentDate(),
                registration.getTimeSlot(), registration.getRegistrationFee(), registration.getStatus(),
                registration.getPaymentStatus(), registration.getChargeBillId(), registration.getQueueTicketId(),
                registration.getVersion(), registration.getCompensationStatus(), registration.getCompensationAction(),
                registration.getCompensationRetryCount());
    }

    private QueueTicketResponse toQueueTicketResponse(QueueTicket ticket) {
        Registration registration = registrationRepository.findById(ticket.getRegistrationId()).orElse(null);
        PatientServiceClient.PatientSummary patientSummary = patientServiceClient.readPatientSummary(ticket.getPatientId(), null);
        String patientName = patientSummary == null || patientSummary.realName() == null || patientSummary.realName().isBlank()
                ? "患者#" + ticket.getPatientId()
                : patientSummary.realName();
        String departmentName = registration == null ? null : registration.getDepartmentName();
        String doctorName = registration == null ? null : registration.getDoctorName();
        String ticketNo = ticket.getQueueNo() == null ? String.valueOf(ticket.getId())
                : "Q" + ticket.getAppointmentDate().toString().replace("-", "") + "-"
                        + String.format("%03d", ticket.getQueueNo());
        return new QueueTicketResponse(ticket.getId(), ticket.getRegistrationId(), ticket.getPatientId(),
                patientName, ticket.getDepartmentId(), departmentName, ticket.getDoctorProfileId(), doctorName,
                ticket.getAppointmentDate(), ticket.getQueueNo(), ticketNo, ticket.getStatus(), ticket.getVersion());
    }

    private void publishRegistrationCreated(Registration registration) {
        outboxEventPublisher.publish("RegistrationCreatedEvent", "Registration", registration.getId(),
                registration.getVersion(), "registration.created.v1", basePayload(registration));
    }

    private void publishRegistrationPaid(Registration registration, ApplyPaymentSucceededRequest request) {
        Map<String, Object> payload = basePayload(registration);
        payload.put("chargeBillId", registration.getChargeBillId());
        payload.put("queueTicketId", registration.getQueueTicketId());
        payload.put("paymentRecordId", request.paymentRecordId());
        payload.put("sourcePaymentEventId", request.eventId());
        payload.put("traceId", request.traceId());
        outboxEventPublisher.publish("RegistrationPaidEvent", "Registration", registration.getId(),
                registration.getVersion(), "registration.paid.v1", payload);
    }

    private void publishRegistrationCancelled(Registration registration) {
        outboxEventPublisher.publish("RegistrationCancelledEvent", "Registration", registration.getId(),
                registration.getVersion(), "registration.cancelled.v1", basePayload(registration));
    }

    private void publishRegistrationCompleted(Registration registration, CompleteRegistrationVisitRequest request) {
        Map<String, Object> payload = basePayload(registration);
        payload.put("visitCaseId", request.visitCaseId());
        payload.put("medicalRecordId", request.medicalRecordId());
        payload.put("archiveId", request.archiveId());
        payload.put("archiveNo", request.archiveNo());
        payload.put("archivedAt", request.archivedAt() == null ? null : request.archivedAt().toString());
        payload.put("sourceEventId", request.eventId());
        payload.put("traceId", request.traceId());
        outboxEventPublisher.publish("RegistrationCompletedEvent", "Registration", registration.getId(),
                registration.getVersion(), "registration.completed.v1", payload);
    }

    private void publishQueueChanged(QueueTicket ticket, String reason) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("queueTicketId", ticket.getId());
        payload.put("registrationId", ticket.getRegistrationId());
        payload.put("patientId", ticket.getPatientId());
        payload.put("departmentId", ticket.getDepartmentId());
        payload.put("doctorProfileId", ticket.getDoctorProfileId());
        payload.put("appointmentDate", ticket.getAppointmentDate() == null
                ? null : ticket.getAppointmentDate().toString());
        payload.put("queueNo", ticket.getQueueNo());
        payload.put("status", ticket.getStatus().name());
        payload.put("reason", reason);
        outboxEventPublisher.publish("QueueChangedEvent", "QueueTicket", ticket.getId(), ticket.getVersion(),
                "registration.queue.changed.v1", payload);
    }

    private Map<String, Object> basePayload(Registration registration) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("registrationId", registration.getId());
        payload.put("registrationNo", registration.getRegistrationNo());
        payload.put("patientId", registration.getPatientId());
        payload.put("departmentId", registration.getDepartmentId());
        payload.put("departmentName", registration.getDepartmentName());
        payload.put("doctorProfileId", registration.getDoctorProfileId());
        payload.put("doctorStaffId", registration.getDoctorStaffId());
        payload.put("doctorName", registration.getDoctorName());
        payload.put("appointmentDate", registration.getAppointmentDate() == null
                ? null : registration.getAppointmentDate().toString());
        payload.put("timeSlot", registration.getTimeSlot());
        payload.put("registrationFee", registration.getRegistrationFee());
        payload.put("chargeBillId", registration.getChargeBillId());
        payload.put("queueTicketId", registration.getQueueTicketId());
        payload.put("status", registration.getStatus().name());
        payload.put("paymentStatus", registration.getPaymentStatus().name());
        return payload;
    }
}

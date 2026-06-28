package com.neusoft.cloudclinic.catalog.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.DoctorSchedule;
import com.neusoft.cloudclinic.catalog.domain.ScheduleStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionDraft;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionItem;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionItemStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionApplyRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionConflictResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionCreateRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionItemPatchRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionItemResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionResponse;
import com.neusoft.cloudclinic.catalog.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.catalog.infrastructure.ai.AiSceneInvokeResponse;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorScheduleRepository;
import com.neusoft.cloudclinic.catalog.repository.ScheduleSuggestionDraftRepository;
import com.neusoft.cloudclinic.catalog.repository.ScheduleSuggestionItemRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.OperationAudit;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OperationAuditRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleSuggestionApplicationService {

    private final ScheduleSuggestionDraftRepository draftRepository;
    private final ScheduleSuggestionItemRepository itemRepository;
    private final DoctorScheduleRepository scheduleRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final StaffProfileRepository staffProfileRepository;
    private final DepartmentRepository departmentRepository;
    private final OperationAuditRepository operationAuditRepository;
    private final CatalogOutboxEventPublisher outboxEventPublisher;
    private final AiSceneClient aiSceneClient;
    private final ObjectMapper objectMapper;
    private final IdempotencyService idempotencyService;

    public ScheduleSuggestionApplicationService(ScheduleSuggestionDraftRepository draftRepository,
            ScheduleSuggestionItemRepository itemRepository, DoctorScheduleRepository scheduleRepository,
            DoctorProfileRepository doctorProfileRepository, StaffProfileRepository staffProfileRepository,
            DepartmentRepository departmentRepository, OperationAuditRepository operationAuditRepository,
            CatalogOutboxEventPublisher outboxEventPublisher, AiSceneClient aiSceneClient, ObjectMapper objectMapper,
            IdempotencyService idempotencyService) {
        this.draftRepository = draftRepository;
        this.itemRepository = itemRepository;
        this.scheduleRepository = scheduleRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.staffProfileRepository = staffProfileRepository;
        this.departmentRepository = departmentRepository;
        this.operationAuditRepository = operationAuditRepository;
        this.outboxEventPublisher = outboxEventPublisher;
        this.aiSceneClient = aiSceneClient;
        this.objectMapper = objectMapper;
        this.idempotencyService = idempotencyService;
    }

    @Transactional
    public ScheduleSuggestionResponse createScheduleSuggestion(ScheduleSuggestionCreateRequest request,
            CurrentUserInfo operator, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "CATALOG_SCHEDULE_SUGGESTION_CREATE",
                "department:" + request.getDepartmentId() + ":start:" + request.getStartDate(),
                request, ScheduleSuggestionResponse.class,
                () -> createScheduleSuggestion(request, operator));
    }

    @Transactional
    public ScheduleSuggestionResponse createScheduleSuggestion(ScheduleSuggestionCreateRequest request,
            CurrentUserInfo operator) {
        requireAdmin(operator);
        LocalDate start = requireDate(request.getStartDate(), "startDate 必填");
        LocalDate end = request.getEndDate() == null ? start : request.getEndDate();
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > 14) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "AI 排班草案范围必须为 1-15 天");
        }
        Department department = departmentRepository.findById(request.getDepartmentId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (department.getStatus() != CatalogStatus.ENABLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "科室已停用");
        }
        List<Long> doctorIds = request.getDoctorProfileIds() == null || request.getDoctorProfileIds().isEmpty()
                ? doctorProfileRepository.findAll().stream().map(DoctorProfile::getId).toList()
                : request.getDoctorProfileIds();

        ScheduleSuggestionDraft draft = new ScheduleSuggestionDraft();
        draft.setDraftNo("SSD" + UUID.randomUUID().toString().replace("-", "").substring(0, 29));
        draft.setDepartmentId(department.getId());
        draft.setDepartmentName(department.getName());
        draft.setStartDate(start);
        draft.setEndDate(end);
        draft.setStatus(ScheduleSuggestionStatus.DRAFT);
        draft.setConstraintsJson(write(request.getConstraints() == null ? Map.of() : request.getConstraints()));
        draft.setCreatedByStaffId(staffId(operator));
        draftRepository.save(draft);

        AiSceneInvokeResponse ai = aiSceneClient.invoke("SCHEDULE_SUGGESTION", "SCHEDULE_SUGGESTION_DRAFT",
                String.valueOf(draft.getId()), staffId(operator), Map.of(
                        "departmentId", department.getId(),
                        "departmentName", department.getName(),
                        "startDate", start.toString(),
                        "endDate", end.toString(),
                        "doctorProfileIds", doctorIds,
                        "constraints", request.getConstraints() == null ? Map.of() : request.getConstraints(),
                        "stream", Boolean.TRUE.equals(request.getStream())));
        draft.setAiRecordId(ai.aiRecordId());
        draft.setStatus(ScheduleSuggestionStatus.READY_FOR_REVIEW);

        List<ScheduleSuggestionItem> items = new ArrayList<>();
        for (Long doctorId : doctorIds) {
            DoctorProfile doctor = doctorProfileRepository.findById(doctorId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            StaffProfile staff = staffProfileRepository.findById(doctor.getStaffId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            if (!Boolean.TRUE.equals(doctor.getCanRegister()) || staff.getStatus() != StaffStatus.ACTIVE
                    || !department.getId().equals(staff.getDepartmentId())) {
                continue;
            }
            LocalDate date = start;
            while (!date.isAfter(end)) {
                items.add(item(draft, doctor, staff, department, date, ScheduleTimeSlot.MORNING, ai));
                items.add(item(draft, doctor, staff, department, date, ScheduleTimeSlot.AFTERNOON, ai));
                date = date.plusDays(1);
            }
        }
        itemRepository.saveAll(items);
        audit("SCHEDULE_SUGGESTION_CREATED", draft, operator, "SUCCESS");
        return toResponse(draft, items);
    }

    @Transactional(readOnly = true)
    public List<ScheduleSuggestionResponse> list(CurrentUserInfo operator, Long departmentId) {
        requireAdmin(operator);
        List<ScheduleSuggestionDraft> drafts = departmentId == null
                ? draftRepository.findAll()
                : draftRepository.findByDepartmentIdOrderByCreatedAtDesc(departmentId);
        return drafts.stream().map(draft -> toResponse(draft,
                itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(draft.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public ScheduleSuggestionResponse get(CurrentUserInfo operator, Long draftId) {
        requireAdmin(operator);
        ScheduleSuggestionDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return toResponse(draft, itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(draftId));
    }

    @Transactional
    public ScheduleSuggestionResponse updateItem(Long draftId, Long itemId, ScheduleSuggestionItemPatchRequest request,
            CurrentUserInfo operator) {
        requireAdmin(operator);
        ScheduleSuggestionDraft draft = requireEditableDraft(draftId);
        ScheduleSuggestionItem item = itemRepository.findById(itemId)
                .filter(candidate -> draftId.equals(candidate.getDraftId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (item.getAppliedScheduleId() != null || item.getItemStatus() == ScheduleSuggestionItemStatus.APPLIED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "已应用明细不能编辑");
        }
        if (Boolean.TRUE.equals(request.excluded())) {
            item.setItemStatus(ScheduleSuggestionItemStatus.EXCLUDED);
            item.setConflictReason("管理员排除");
        } else {
            if (request.doctorProfileId() != null && !request.doctorProfileId().equals(item.getDoctorProfileId())) {
                DoctorProfile doctor = doctorProfileRepository.findById(request.doctorProfileId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
                StaffProfile staff = staffProfileRepository.findById(doctor.getStaffId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
                if (!Boolean.TRUE.equals(doctor.getCanRegister()) || staff.getStatus() != StaffStatus.ACTIVE
                        || !draft.getDepartmentId().equals(staff.getDepartmentId())) {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "医生不可排班到当前科室");
                }
                item.setDoctorProfileId(doctor.getId());
                item.setStaffId(staff.getId());
                item.setDoctorName(staff.getName());
                item.setRegistrationFee(doctor.getRegistrationFee());
            }
            if (request.scheduleDate() != null) {
                item.setScheduleDate(request.scheduleDate());
            }
            if (request.timeSlot() != null) {
                item.setTimeSlot(request.timeSlot());
            }
            if (request.totalQuota() != null) {
                item.setTotalQuota(request.totalQuota());
            }
            if (request.registrationFee() != null) {
                item.setRegistrationFee(request.registrationFee());
            }
            item.setItemStatus(ScheduleSuggestionItemStatus.PENDING);
            item.setConflictReason(null);
        }
        if (request.aiReason() != null && !request.aiReason().isBlank()) {
            item.setAiReason(request.aiReason());
        }
        audit("SCHEDULE_SUGGESTION_ITEM_EDITED", draft, operator, "SUCCESS");
        return toResponse(draft, itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(draftId));
    }

    @Transactional
    public ScheduleSuggestionConflictResponse checkConflicts(CurrentUserInfo operator, Long draftId,
            String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "CATALOG_SCHEDULE_CONFLICT_CHECK",
                "scheduleSuggestion:" + draftId, Map.of("draftId", draftId),
                ScheduleSuggestionConflictResponse.class,
                () -> checkConflicts(operator, draftId));
    }

    @Transactional
    public ScheduleSuggestionConflictResponse checkConflicts(CurrentUserInfo operator, Long draftId) {
        requireAdmin(operator);
        ScheduleSuggestionDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<ScheduleSuggestionItem> items = itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(draftId);
        List<ScheduleSuggestionItem> conflicts = markConflicts(draft, items);
        int applicable = (int) items.stream()
                .filter(item -> item.getItemStatus() == ScheduleSuggestionItemStatus.PENDING)
                .count();
        return new ScheduleSuggestionConflictResponse(draftId, items.size(), conflicts.size(), applicable,
                conflicts.stream().map(this::toItemResponse).toList());
    }

    @Transactional
    public ScheduleSuggestionResponse apply(Long draftId, ScheduleSuggestionApplyRequest request,
            CurrentUserInfo operator, String idempotencyKey) {
        return idempotencyService.execute(idempotencyKey, "CATALOG_SCHEDULE_SUGGESTION_APPLY",
                "scheduleSuggestion:" + draftId, request, ScheduleSuggestionResponse.class,
                () -> apply(draftId, request, operator));
    }

    @Transactional
    public ScheduleSuggestionResponse apply(Long draftId, ScheduleSuggestionApplyRequest request,
            CurrentUserInfo operator) {
        requireAdmin(operator);
        ScheduleSuggestionDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (draft.getStatus() == ScheduleSuggestionStatus.APPLIED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "草案已全部应用");
        }
        List<ScheduleSuggestionItem> items = itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(draftId);
        List<ScheduleSuggestionItem> conflicts = markConflicts(draft, items);
        if (!conflicts.isEmpty() && selectedItems(request, items).stream().anyMatch(conflicts::contains)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "正式排班唯一约束冲突");
        }
        List<ScheduleSuggestionItem> selected = selectedItems(request, items).stream()
                .filter(item -> item.getItemStatus() == ScheduleSuggestionItemStatus.PENDING)
                .toList();
        if (selected.isEmpty()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "没有可应用的排班明细");
        }
        for (ScheduleSuggestionItem item : selected) {
            DoctorSchedule schedule = new DoctorSchedule();
            schedule.setDoctorProfileId(item.getDoctorProfileId());
            schedule.setStaffId(item.getStaffId());
            schedule.setDoctorName(item.getDoctorName());
            schedule.setDepartmentId(item.getDepartmentId());
            schedule.setDepartmentName(item.getDepartmentName());
            schedule.setScheduleDate(item.getScheduleDate());
            schedule.setTimeSlot(item.getTimeSlot());
            schedule.setTotalQuota(item.getTotalQuota());
            schedule.setRemainingQuota(item.getTotalQuota());
            schedule.setRegistrationFee(item.getRegistrationFee());
            schedule.setStatus(ScheduleStatus.OPEN);
            schedule.setSource("AI_SUGGESTION");
            scheduleRepository.save(schedule);
            item.setAppliedScheduleId(schedule.getId());
            item.setItemStatus(ScheduleSuggestionItemStatus.APPLIED);
            item.setConflictReason(null);
        }
        boolean allApplied = items.stream().allMatch(item -> item.getItemStatus() == ScheduleSuggestionItemStatus.APPLIED
                || item.getItemStatus() == ScheduleSuggestionItemStatus.EXCLUDED);
        draft.setStatus(allApplied ? ScheduleSuggestionStatus.APPLIED : ScheduleSuggestionStatus.PARTIALLY_APPLIED);
        draft.setAppliedByStaffId(staffId(operator));
        draft.setAppliedAt(LocalDateTime.now());
        audit("SCHEDULE_SUGGESTION_APPLIED", draft, operator, "SUCCESS");
        outboxEventPublisher.publish("ScheduleSuggestionAppliedEvent", "ScheduleSuggestionDraft", draft.getId(),
                draft.getVersion(), "catalog.schedule-suggestion.applied.v1",
                Map.of("draftId", draft.getId(), "departmentId", draft.getDepartmentId(),
                        "appliedItemCount", selected.size(), "applyStatus", draft.getStatus().name(),
                        "appliedAt", draft.getAppliedAt().toString()));
        return toResponse(draft, items);
    }

    private ScheduleSuggestionItem item(ScheduleSuggestionDraft draft, DoctorProfile doctor, StaffProfile staff,
            Department department, LocalDate date, ScheduleTimeSlot slot, AiSceneInvokeResponse ai) {
        ScheduleSuggestionItem item = new ScheduleSuggestionItem();
        item.setDraftId(draft.getId());
        item.setDoctorProfileId(doctor.getId());
        item.setStaffId(staff.getId());
        item.setDoctorName(staff.getName());
        item.setDepartmentId(department.getId());
        item.setDepartmentName(department.getName());
        item.setScheduleDate(date);
        item.setTimeSlot(slot);
        item.setTotalQuota(doctor.getConsultationCapacity() == null ? 20 : doctor.getConsultationCapacity());
        item.setRegistrationFee(doctor.getRegistrationFee());
        item.setItemStatus(ScheduleSuggestionItemStatus.PENDING);
        item.setAiReason("AI " + (ai.promptVersion() == null ? "未标注版本" : ai.promptVersion()) + " 建议覆盖 "
                + department.getName() + " " + date + " " + slot.name());
        return item;
    }

    private ScheduleSuggestionResponse toResponse(ScheduleSuggestionDraft draft, List<ScheduleSuggestionItem> items) {
        return new ScheduleSuggestionResponse(draft.getId(), draft.getDraftNo(), draft.getDepartmentId(),
                draft.getDepartmentName(), draft.getStartDate(), draft.getEndDate(), draft.getStatus(),
                draft.getAiRecordId(), draft.getConstraintsJson(), draft.getCreatedByStaffId(),
                draft.getAppliedByStaffId(), draft.getAppliedAt(), items.stream().map(this::toItemResponse).toList());
    }

    private ScheduleSuggestionItemResponse toItemResponse(ScheduleSuggestionItem item) {
        return new ScheduleSuggestionItemResponse(item.getId(), item.getDoctorProfileId(), item.getStaffId(),
                item.getDoctorName(), item.getDepartmentId(), item.getDepartmentName(), item.getScheduleDate(),
                item.getTimeSlot(), item.getTotalQuota(), item.getRegistrationFee(), item.getAppliedScheduleId(),
                item.getItemStatus(), item.getConflictReason(), item.getAiReason());
    }

    private ScheduleSuggestionDraft requireEditableDraft(Long draftId) {
        ScheduleSuggestionDraft draft = draftRepository.findById(draftId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (draft.getStatus() == ScheduleSuggestionStatus.APPLIED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "已全部应用的草案不能编辑");
        }
        return draft;
    }

    private List<ScheduleSuggestionItem> markConflicts(ScheduleSuggestionDraft draft, List<ScheduleSuggestionItem> items) {
        List<ScheduleSuggestionItem> conflicts = new ArrayList<>();
        for (ScheduleSuggestionItem item : items) {
            if (item.getItemStatus() == ScheduleSuggestionItemStatus.APPLIED
                    || item.getItemStatus() == ScheduleSuggestionItemStatus.EXCLUDED) {
                continue;
            }
            boolean conflict = scheduleRepository.existsByDoctorProfileIdAndDepartmentIdAndScheduleDateAndTimeSlot(
                    item.getDoctorProfileId(), item.getDepartmentId(), item.getScheduleDate(), item.getTimeSlot());
            if (conflict) {
                item.setItemStatus(ScheduleSuggestionItemStatus.CONFLICT);
                item.setConflictReason("正式排班已存在相同医生、科室、日期和时段");
                conflicts.add(item);
            } else {
                item.setItemStatus(ScheduleSuggestionItemStatus.PENDING);
                item.setConflictReason(null);
            }
        }
        draft.setStatus(conflicts.isEmpty() ? ScheduleSuggestionStatus.READY_FOR_REVIEW
                : ScheduleSuggestionStatus.CONFLICTED);
        return conflicts;
    }

    private List<ScheduleSuggestionItem> selectedItems(ScheduleSuggestionApplyRequest request,
            List<ScheduleSuggestionItem> items) {
        if (request == null || Boolean.TRUE.equals(request.applyAll())
                || request.itemIds() == null || request.itemIds().isEmpty()) {
            return items;
        }
        Set<Long> selectedIds = new HashSet<>(request.itemIds());
        return items.stream().filter(item -> selectedIds.contains(item.getId())).toList();
    }

    private LocalDate requireDate(LocalDate value, String message) {
        if (value == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
        return value;
    }

    private Long staffId(CurrentUserInfo operator) {
        return operator == null ? null : operator.getStaffId();
    }

    private void requireAdmin(CurrentUserInfo operator) {
        if (operator == null || !"ADMIN".equals(operator.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only administrators can manage AI schedule suggestions");
        }
    }

    private void audit(String operationType, ScheduleSuggestionDraft draft, CurrentUserInfo operator, String result) {
        OperationAudit audit = new OperationAudit();
        audit.setOperationType(operationType);
        audit.setBusinessType("ScheduleSuggestionDraft");
        audit.setBusinessId(String.valueOf(draft.getId()));
        audit.setOperatorId(String.valueOf(staffId(operator) == null ? "system" : staffId(operator)));
        audit.setOperatorRole(operator == null ? null : operator.getActiveRole());
        audit.setDetailJson(write(Map.of("draftNo", draft.getDraftNo(), "status", draft.getStatus().name())));
        audit.setResult(result);
        operationAuditRepository.save(audit);
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "schedule suggestion serialize failed");
        }
    }
}

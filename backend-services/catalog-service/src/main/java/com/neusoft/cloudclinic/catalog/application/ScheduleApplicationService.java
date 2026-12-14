package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.DoctorSchedule;
import com.neusoft.cloudclinic.catalog.domain.ScheduleStatus;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorSummaryResponse;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewRequest;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewResponse;
import com.neusoft.cloudclinic.catalog.dto.ReleaseScheduleResponse;
import com.neusoft.cloudclinic.catalog.dto.ReserveScheduleResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSnapshotResponse;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorScheduleRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class ScheduleApplicationService {

    private final DoctorScheduleRepository scheduleRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final StaffProfileRepository staffProfileRepository;
    private final DepartmentRepository departmentRepository;
    private final IdempotencyService idempotencyService;

    public ScheduleApplicationService(DoctorScheduleRepository scheduleRepository,
            DoctorProfileRepository doctorProfileRepository,
            StaffProfileRepository staffProfileRepository,
            DepartmentRepository departmentRepository,
            IdempotencyService idempotencyService) {
        this.scheduleRepository = scheduleRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.staffProfileRepository = staffProfileRepository;
        this.departmentRepository = departmentRepository;
        this.idempotencyService = idempotencyService;
    }

    public List<ScheduleSnapshotResponse> findAvailableSchedules(Long departmentId, Long doctorProfileId,
            LocalDate startDate, LocalDate endDate) {
        if (startDate == null) {
            startDate = LocalDate.now();
        }
        LocalDate start = startDate;
        LocalDate end = endDate == null ? start.plusDays(7) : endDate;
        if (ChronoUnit.DAYS.between(start, end) > 31) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "排班查询范围不能超过31天");
        }
        return scheduleRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.between(root.get("scheduleDate"), start, end));
            predicates.add(cb.equal(root.get("status"), ScheduleStatus.OPEN));
            predicates.add(cb.greaterThan(root.get("remainingQuota"), 0));
            if (departmentId != null) {
                predicates.add(cb.equal(root.get("departmentId"), departmentId));
            }
            if (doctorProfileId != null) {
                predicates.add(cb.equal(root.get("doctorProfileId"), doctorProfileId));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }).stream().map(CatalogMappingSupport::toScheduleResponse).toList();
    }

    @Transactional
    public ScheduleSnapshotResponse createSchedule(ScheduleRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        validateQuota(request.getTotalQuota(), request.getRemainingQuota());
        DoctorProfile doctor = activeDoctor(request.getDoctorProfileId());
        StaffProfile staff = activeStaff(doctor.getStaffId());
        Department department = enabledDepartment(request.getDepartmentId());
        if (scheduleRepository.existsByDoctorProfileIdAndDepartmentIdAndScheduleDateAndTimeSlot(
                request.getDoctorProfileId(), request.getDepartmentId(), request.getScheduleDate(), request.getTimeSlot())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "排班已存在");
        }
        DoctorSchedule schedule = new DoctorSchedule();
        apply(schedule, request, doctor, staff, department);
        schedule.setSource("MANUAL");
        return CatalogMappingSupport.toScheduleResponse(scheduleRepository.save(schedule));
    }

    @Transactional
    public ScheduleSnapshotResponse updateSchedule(Long id, ScheduleRequest request, CurrentUserInfo operator) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        validateQuota(request.getTotalQuota(), request.getRemainingQuota());
        DoctorSchedule schedule = scheduleRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        DoctorProfile doctor = activeDoctor(request.getDoctorProfileId());
        StaffProfile staff = activeStaff(doctor.getStaffId());
        Department department = enabledDepartment(request.getDepartmentId());
        boolean duplicate = scheduleRepository.findAll((root, query, cb) -> cb.and(
                        cb.equal(root.get("doctorProfileId"), request.getDoctorProfileId()),
                        cb.equal(root.get("departmentId"), request.getDepartmentId()),
                        cb.equal(root.get("scheduleDate"), request.getScheduleDate()),
                        cb.equal(root.get("timeSlot"), request.getTimeSlot()),
                        cb.notEqual(root.get("id"), id)))
                .stream().findAny().isPresent();
        if (duplicate) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "排班已存在");
        }
        apply(schedule, request, doctor, staff, department);
        return CatalogMappingSupport.toScheduleResponse(schedule);
    }

    public ReservePreviewResponse reservePreview(Long scheduleId, ReservePreviewRequest request) {
        DoctorSchedule schedule = scheduleRepository.findById(scheduleId).orElse(null);
        if (schedule == null) {
            return new ReservePreviewResponse(false, "排班不存在", null, null, null);
        }
        ReservationFacts facts = reservationFacts(schedule);
        String reason = unavailableReason(schedule, facts.department(), facts.doctor(), facts.staff());
        return new ReservePreviewResponse(reason == null, reason,
                CatalogMappingSupport.toScheduleResponse(schedule), facts.departmentResponse(), facts.doctorResponse(schedule));
    }

    @Transactional
    public ReserveScheduleResponse reserve(Long scheduleId, ReservePreviewRequest request, String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? "catalog-reserve:" + scheduleId + ":" + request.getPatientId() + ":" + java.util.UUID.randomUUID()
                : idempotencyKey;
        return idempotencyService.execute(key, "CATALOG_SCHEDULE_RESERVE",
                "schedule:" + scheduleId + ":patient:" + request.getPatientId(), request,
                ReserveScheduleResponse.class, () -> reserveSchedule(scheduleId, request));
    }

    @Transactional
    public ReleaseScheduleResponse release(Long scheduleId, ReservePreviewRequest request, String idempotencyKey) {
        if (request.getRegistrationId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "registrationId is required to release a slot");
        }
        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? "catalog-release:registration:" + request.getRegistrationId() + ":schedule:" + scheduleId
                : idempotencyKey;
        return idempotencyService.execute(key, "CATALOG_SCHEDULE_RELEASE",
                "registration:" + request.getRegistrationId() + ":schedule:" + scheduleId, request,
                ReleaseScheduleResponse.class, () -> releaseSchedule(scheduleId, request));
    }

    private ReleaseScheduleResponse releaseSchedule(Long scheduleId, ReservePreviewRequest request) {
        DoctorSchedule schedule = scheduleRepository.findWithLockById(scheduleId).orElse(null);
        if (schedule == null) {
            return new ReleaseScheduleResponse(false, "排班不存在", null);
        }
        int total = schedule.getTotalQuota() == null ? 0 : schedule.getTotalQuota();
        int remaining = schedule.getRemainingQuota() == null ? 0 : schedule.getRemainingQuota();
        if (remaining >= total) {
            return new ReleaseScheduleResponse(false, "号源已满，无需释放",
                    CatalogMappingSupport.toScheduleResponse(schedule));
        }
        schedule.setRemainingQuota(remaining + 1);
        return new ReleaseScheduleResponse(true, null, CatalogMappingSupport.toScheduleResponse(schedule));
    }

    private ReserveScheduleResponse reserveSchedule(Long scheduleId, ReservePreviewRequest request) {
        DoctorSchedule schedule = scheduleRepository.findWithLockById(scheduleId).orElse(null);
        if (schedule == null) {
            return new ReserveScheduleResponse(false, "排班不存在", null, null, null);
        }
        ReservationFacts facts = reservationFacts(schedule);
        String reason = unavailableReason(schedule, facts.department(), facts.doctor(), facts.staff());
        if (reason != null) {
            return new ReserveScheduleResponse(false, reason,
                    CatalogMappingSupport.toScheduleResponse(schedule), facts.departmentResponse(), facts.doctorResponse(schedule));
        }
        schedule.setRemainingQuota(schedule.getRemainingQuota() - 1);
        return new ReserveScheduleResponse(true, null,
                CatalogMappingSupport.toScheduleResponse(schedule), facts.departmentResponse(), facts.doctorResponse(schedule));
    }

    private String unavailableReason(DoctorSchedule schedule, Department department, DoctorProfile doctor, StaffProfile staff) {
        if (schedule.getStatus() != ScheduleStatus.OPEN) {
            return "排班未开放";
        }
        if (schedule.getRemainingQuota() == null || schedule.getRemainingQuota() <= 0) {
            return "剩余号源不足";
        }
        if (department == null || department.getStatus() != CatalogStatus.ENABLED) {
            return "科室已停用";
        }
        if (doctor == null || !Boolean.TRUE.equals(doctor.getCanRegister()) || staff == null || staff.getStatus() != StaffStatus.ACTIVE) {
            return "医生不可挂号";
        }
        return null;
    }

    private ReservationFacts reservationFacts(DoctorSchedule schedule) {
        Department department = departmentRepository.findById(schedule.getDepartmentId()).orElse(null);
        DoctorProfile doctor = doctorProfileRepository.findById(schedule.getDoctorProfileId()).orElse(null);
        StaffProfile staff = doctor == null ? null : staffProfileRepository.findById(doctor.getStaffId()).orElse(null);
        return new ReservationFacts(department, doctor, staff);
    }

    private void apply(DoctorSchedule schedule, ScheduleRequest request, DoctorProfile doctor,
            StaffProfile staff, Department department) {
        schedule.setDoctorProfileId(doctor.getId());
        schedule.setStaffId(staff.getId());
        schedule.setDoctorName(staff.getName());
        schedule.setDepartmentId(department.getId());
        schedule.setDepartmentName(department.getName());
        schedule.setScheduleDate(request.getScheduleDate());
        schedule.setTimeSlot(request.getTimeSlot());
        schedule.setTotalQuota(request.getTotalQuota());
        schedule.setRemainingQuota(request.getRemainingQuota() == null ? request.getTotalQuota() : request.getRemainingQuota());
        schedule.setRegistrationFee(request.getRegistrationFee() == null ? doctor.getRegistrationFee() : request.getRegistrationFee());
        schedule.setStatus(request.getStatus() == null ? ScheduleStatus.OPEN : request.getStatus());
    }

    private DoctorProfile activeDoctor(Long doctorProfileId) {
        DoctorProfile doctor = doctorProfileRepository.findById(doctorProfileId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!Boolean.TRUE.equals(doctor.getCanRegister())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "医生不可挂号");
        }
        return doctor;
    }

    private StaffProfile activeStaff(Long staffId) {
        StaffProfile staff = staffProfileRepository.findById(staffId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (staff.getStatus() != StaffStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工已停用");
        }
        return staff;
    }

    private Department enabledDepartment(Long departmentId) {
        Department department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (department.getStatus() != CatalogStatus.ENABLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "科室已停用");
        }
        return department;
    }

    private void validateQuota(Integer totalQuota, Integer remainingQuota) {
        int remaining = remainingQuota == null ? totalQuota : remainingQuota;
        if (totalQuota == null || totalQuota < 0 || remaining < 0 || remaining > totalQuota) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "号源数量不合法");
        }
    }

    private record ReservationFacts(Department department, DoctorProfile doctor, StaffProfile staff) {
        DepartmentResponse departmentResponse() {
            return department == null ? null : CatalogMappingSupport.toDepartmentResponse(department);
        }

        DoctorSummaryResponse doctorResponse(DoctorSchedule schedule) {
            return doctor == null || staff == null
                    ? null
                    : CatalogMappingSupport.toDoctorSummary(doctor, staff,
                            List.of(CatalogMappingSupport.toScheduleResponse(schedule)));
        }
    }
}

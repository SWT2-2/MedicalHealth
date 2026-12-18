package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.DisableStaffRequest;
import com.neusoft.cloudclinic.catalog.dto.DoctorDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffResponse;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.dto.BindAccountRolesCommand;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.dto.CreateStaffAccountCommand;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.dto.DisableAccountCommand;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.PageRequest;
import com.neusoft.cloudclinic.common.api.PageResult;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class StaffApplicationService {

    private static final Logger log = LoggerFactory.getLogger(StaffApplicationService.class);

    private final StaffProfileRepository staffRepository;
    private final DepartmentRepository departmentRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final AuthServiceClient authServiceClient;
    private final StaffAccountBindingStateWriter bindingStateWriter;

    public StaffApplicationService(StaffProfileRepository staffRepository,
            DepartmentRepository departmentRepository,
            DoctorProfileRepository doctorProfileRepository,
            AuthServiceClient authServiceClient,
            StaffAccountBindingStateWriter bindingStateWriter) {
        this.staffRepository = staffRepository;
        this.departmentRepository = departmentRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.authServiceClient = authServiceClient;
        this.bindingStateWriter = bindingStateWriter;
    }

    public PageResult<StaffResponse> listStaff(StaffRole role, StaffStatus status, Long departmentId,
            PageRequest pageRequest) {
        Page<StaffProfile> page = staffRepository.findAll((root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (role != null) {
                predicates.add(cb.equal(root.get("staffRole"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (departmentId != null) {
                predicates.add(cb.equal(root.get("departmentId"), departmentId));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, PageSupport.toPageable(pageRequest));
        Map<Long, Long> doctorProfileIds = new java.util.HashMap<>();
        List<Long> staffIds = page.getContent().stream().map(StaffProfile::getId).toList();
        if (!staffIds.isEmpty()) {
            doctorProfileRepository.findByStaffIdIn(staffIds)
                    .forEach(doctor -> doctorProfileIds.put(doctor.getStaffId(), doctor.getId()));
        }
        return PageResult.of(page.map(staff -> CatalogMappingSupport.toStaffResponse(staff,
                        doctorProfileIds.get(staff.getId()))).getContent(), page.getTotalElements(),
                pageRequest == null ? 1 : pageRequest.getPage(), pageRequest == null ? 20 : pageRequest.getSize());
    }

    public StaffResponse getStaff(Long id) {
        StaffProfile staff = staffRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return CatalogMappingSupport.toStaffResponse(staff, doctorProfileIdOf(staff.getId()));
    }

    @Transactional
    public StaffResponse createStaff(StaffRequest request, CurrentUserInfo operator, String traceId) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        if (staffRepository.existsByStaffNo(request.getStaffNo())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工编号已存在");
        }
        Department department = enabledDepartment(request.getDepartmentId());
        StaffProfile staff = new StaffProfile();
        apply(staff, request, department);
        staff = staffRepository.save(staff);
        Long profileId = ensureDoctorProfileIfNeeded(staff, department);
        bindAccountIfNeeded(staff, request, profileId, traceId);
        return CatalogMappingSupport.toStaffResponse(staff, profileId);
    }

    @Transactional
    public StaffResponse updateStaff(Long id, StaffRequest request, CurrentUserInfo operator, String traceId) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        StaffProfile staff = staffRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        staffRepository.findByStaffNo(request.getStaffNo())
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工编号已存在");
                });
        Department department = enabledDepartment(request.getDepartmentId());
        apply(staff, request, department);
        Long profileId = ensureDoctorProfileIfNeeded(staff, department);
        bindAccountIfNeeded(staff, request, profileId, traceId);
        return CatalogMappingSupport.toStaffResponse(staff, profileId);
    }

    @Transactional
    public StaffResponse disableStaff(Long id, String reason, CurrentUserInfo operator, String traceId) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "停用原因不能为空");
        }
        StaffProfile staff = staffRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        staff.setStatus(StaffStatus.INACTIVE);
        if (staff.getAuthAccountId() != null) {
            try {
                authServiceClient.disableAccount(staff.getAuthAccountId(), new DisableAccountCommand(reason, staff.getTenant()), traceId);
                staff.setAccountBindingStatus(AccountBindingStatus.BOUND);
                staff.setBindingFailureReason(null);
            } catch (BusinessException ex) {
                if (ex.getErrorCode() == ErrorCode.DOWNSTREAM_UNAVAILABLE) {
                    staff.setAccountBindingStatus(AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE);
                } else {
                    staff.setAccountBindingStatus(AccountBindingStatus.PERMISSION_SYNC_FAILED);
                }
                staff.setBindingFailureReason(ex.getMessage());
            }
        }
        return CatalogMappingSupport.toStaffResponse(staff, doctorProfileIdOf(staff.getId()));
    }

    @Transactional
    public DoctorDetailResponse createDoctor(DoctorRequest request, CurrentUserInfo operator, String traceId) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        if (request.getStaffRole() != StaffRole.DOCTOR) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "医生角色必须为DOCTOR");
        }
        if (staffRepository.existsByStaffNo(request.getStaffNo())) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工编号已存在");
        }
        Department department = enabledDepartment(request.getDepartmentId());
        StaffProfile staff = new StaffProfile();
        apply(staff, request, department);
        staff = staffRepository.save(staff);
        DoctorProfile doctor = new DoctorProfile();
        doctor.setStaffId(staff.getId());
        doctor.setSpecialty(request.getSpecialty());
        doctor.setIntroduction(request.getIntroduction());
        doctor.setRegistrationFee(request.getRegistrationFee());
        doctor.setConsultationCapacity(request.getConsultationCapacity());
        doctor.setCanRegister(request.getCanRegister() == null || request.getCanRegister());
        doctor = doctorProfileRepository.save(doctor);
        bindAccountIfNeeded(staff, request, doctor.getId(), traceId);
        return CatalogMappingSupport.toDoctorDetail(doctor, staff, List.of());
    }

    @Transactional
    public DoctorDetailResponse updateDoctor(Long doctorProfileId, DoctorRequest request, CurrentUserInfo operator, String traceId) {
        CatalogAuthorizationSupport.requireAdmin(operator);
        if (request.getStaffRole() != StaffRole.DOCTOR) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "医生角色必须为DOCTOR");
        }
        DoctorProfile doctor = doctorProfileRepository.findById(doctorProfileId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        StaffProfile staff = staffRepository.findById(doctor.getStaffId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        staffRepository.findByStaffNo(request.getStaffNo())
                .filter(existing -> !existing.getId().equals(staff.getId()))
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, "员工编号已存在");
                });
        apply(staff, request, enabledDepartment(request.getDepartmentId()));
        doctor.setSpecialty(request.getSpecialty());
        doctor.setIntroduction(request.getIntroduction());
        doctor.setRegistrationFee(request.getRegistrationFee());
        doctor.setConsultationCapacity(request.getConsultationCapacity());
        doctor.setCanRegister(request.getCanRegister() == null || request.getCanRegister());
        bindAccountIfNeeded(staff, request, doctorProfileId, traceId);
        return CatalogMappingSupport.toDoctorDetail(doctor, staff, List.of());
    }

    private void bindAccountIfNeeded(StaffProfile staff, StaffRequest request, Long profileId, String traceId) {
        Long authAccountId = request.getAuthAccountId();
        Long createdAuthAccountId = null;
        AtomicBoolean compensationTriggered = new AtomicBoolean(false);
        if (authAccountId == null && StringUtils.hasText(request.getAccountUsername())) {
            authAccountId = createAuthAccount(staff, request, profileId, traceId);
            createdAuthAccountId = authAccountId;
            registerRollbackCompensation(createdAuthAccountId, request.getTenant(), traceId,
                    compensationTriggered);
        }
        if (authAccountId == null) {
            return;
        }
        try {
            if (request.getRoles() == null || request.getRoles().isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "绑定账号时 roles 必填");
            }
            if (!StringUtils.hasText(request.getDefaultRole())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "绑定账号时 defaultRole 必填");
            }
            if (staffRepository.existsByAuthAccountIdAndIdNot(authAccountId, staff.getId())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "账号已绑定其他员工");
            }
            staff.setAuthAccountId(authAccountId);
            staff.setTenant(request.getTenant());
            flushStaffBinding();
            bindAccountRoles(staff, request, authAccountId, profileId, traceId);
        } catch (RuntimeException ex) {
            compensateOrphanAccount(createdAuthAccountId, request.getTenant(), traceId, compensationTriggered);
            throw ex;
        }
    }

    private void registerRollbackCompensation(Long createdAuthAccountId, String tenant, String traceId,
            AtomicBoolean compensationTriggered) {
        if (createdAuthAccountId == null
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                    compensateOrphanAccount(createdAuthAccountId, tenant, traceId, compensationTriggered);
                }
            }
        });
    }

    private void compensateOrphanAccount(Long createdAuthAccountId, String tenant, String traceId,
            AtomicBoolean compensationTriggered) {
        if (createdAuthAccountId == null || !compensationTriggered.compareAndSet(false, true)) {
            return;
        }
        try {
            authServiceClient.disableAccount(createdAuthAccountId,
                    new DisableAccountCommand("catalog staff binding rollback compensation", tenant),
                    traceId);
            log.warn("Disabled orphan auth account [{}] after staff account binding rolled back",
                    createdAuthAccountId);
        } catch (RuntimeException ex) {
            log.warn("Failed to disable orphan auth account [{}] after staff account binding rolled back: {}",
                    createdAuthAccountId, ex.getMessage());
        }
    }

    private Long createAuthAccount(StaffProfile staff, StaffRequest request, Long profileId, String traceId) {
        if (!StringUtils.hasText(request.getAccountPassword())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "创建院内账号时 accountPassword 必填");
        }
        if (request.getRoles() == null || request.getRoles().isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "创建院内账号时 roles 必填");
        }
        if (!StringUtils.hasText(request.getDefaultRole())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "创建院内账号时 defaultRole 必填");
        }
        try {
            var account = authServiceClient.createStaffAccount(
                    new CreateStaffAccountCommand(request.getAccountUsername(), request.getAccountPassword(),
                            request.getRoles(), request.getDefaultRole(), staff.getId(), staff.getDepartmentId(),
                            profileId, request.getTenant()),
                    traceId);
            staff.setAccountBindingStatus(AccountBindingStatus.BOUND);
            staff.setBindingFailureReason(null);
            return account.accountId();
        } catch (BusinessException ex) {
            AccountBindingStatus failureStatus = ex.getErrorCode() == ErrorCode.DOWNSTREAM_UNAVAILABLE
                    ? AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE
                    : AccountBindingStatus.ACCOUNT_BIND_FAILED;
            staff.setBindingFailureReason(ex.getMessage());
            staff.setAccountBindingStatus(failureStatus);
            recordBindingFailure(staff.getId(), failureStatus, ex.getMessage());
            staffRepository.saveAndFlush(staff);
            throw ex;
        }
    }

    private void recordBindingFailure(Long staffId, AccountBindingStatus status, String failureReason) {
        if (staffId == null) {
            return;
        }
        try {
            bindingStateWriter.recordBindingFailure(staffId, status, failureReason);
        } catch (RuntimeException ex) {
            log.warn("Failed to persist account binding failure state for staff [{}]: {}", staffId,
                    ex.getMessage());
        }
    }

    private void flushStaffBinding() {
        try {
            staffRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "账号已绑定其他员工");
        }
    }

    private void bindAccountRoles(StaffProfile staff, StaffRequest request, Long authAccountId, Long profileId, String traceId) {
        try {
            authServiceClient.bindAccountRoles(authAccountId,
                    new BindAccountRolesCommand(request.getRoles(), request.getDefaultRole(), staff.getId(),
                            staff.getDepartmentId(), profileId, request.getTenant()),
                    traceId);
            staff.setAccountBindingStatus(AccountBindingStatus.BOUND);
            staff.setBindingFailureReason(null);
        } catch (BusinessException ex) {
            staff.setBindingFailureReason(ex.getMessage());
            staff.setAccountBindingStatus(ex.getErrorCode() == ErrorCode.DOWNSTREAM_UNAVAILABLE
                    ? AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE
                    : AccountBindingStatus.ACCOUNT_BIND_FAILED);
        }
        staffRepository.saveAndFlush(staff);
    }

    private Long ensureDoctorProfileIfNeeded(StaffProfile staff, Department department) {
        if (staff.getStaffRole() != StaffRole.DOCTOR) {
            return null;
        }
        DoctorProfile doctor = doctorProfileRepository.findByStaffId(staff.getId())
                .orElseGet(() -> {
                    DoctorProfile created = new DoctorProfile();
                    created.setStaffId(staff.getId());
                    created.setSpecialty(department.getName());
                    created.setIntroduction("门诊医生，可在医生/排班页面继续完善专长、简介和挂号配置。");
                    created.setRegistrationFee(BigDecimal.ZERO);
                    created.setConsultationCapacity(30);
                    created.setCanRegister(false);
                    return doctorProfileRepository.saveAndFlush(created);
                });
        return doctor.getId();
    }

    private Long doctorProfileIdOf(Long staffId) {
        if (staffId == null) {
            return null;
        }
        return doctorProfileRepository.findByStaffId(staffId).map(DoctorProfile::getId).orElse(null);
    }

    private Department enabledDepartment(Long departmentId) {
        Department department = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (department.getStatus() != CatalogStatus.ENABLED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "科室已停用");
        }
        return department;
    }

    private void apply(StaffProfile staff, StaffRequest request, Department department) {
        staff.setStaffNo(request.getStaffNo());
        staff.setName(request.getName());
        staff.setStaffRole(request.getStaffRole());
        staff.setDepartmentId(department.getId());
        staff.setDepartmentName(department.getName());
        staff.setTitle(request.getTitle());
        staff.setPhone(request.getPhone());
        staff.setStatus(request.getStatus() == null ? StaffStatus.ACTIVE : request.getStatus());
        staff.setTenant(request.getTenant());
        if (staff.getAccountBindingStatus() == null) {
            staff.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        }
    }
}

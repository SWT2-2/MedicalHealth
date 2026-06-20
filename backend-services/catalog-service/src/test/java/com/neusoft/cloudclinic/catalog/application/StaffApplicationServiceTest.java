package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DepartmentType;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.DoctorDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffResponse;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.dto.BindAccountRolesCommand;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StaffApplicationServiceTest {

    private final StaffProfileRepository staffRepository = mock(StaffProfileRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final DoctorProfileRepository doctorProfileRepository = mock(DoctorProfileRepository.class);
    private final AuthServiceClient authServiceClient = mock(AuthServiceClient.class);
    private final StaffApplicationService service = new StaffApplicationService(
            staffRepository, departmentRepository, doctorProfileRepository, authServiceClient);

    @Test
    void createDoctorBindsAccountWithDoctorProfileId() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9001L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setTenant("default");
        Department department = department(10L);
        ArgumentCaptor<StaffProfile> staffCaptor = ArgumentCaptor.forClass(StaffProfile.class);

        when(staffRepository.existsByStaffNo("DOC-001")).thenReturn(false);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.save(any(StaffProfile.class))).thenAnswer(invocation -> {
            StaffProfile staff = invocation.getArgument(0);
            setId(staff, 20L);
            return staff;
        });
        when(doctorProfileRepository.save(any(DoctorProfile.class))).thenAnswer(invocation -> {
            DoctorProfile doctor = invocation.getArgument(0);
            setId(doctor, 30L);
            return doctor;
        });
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 20L)).thenReturn(false);

        service.createDoctor(request, adminUser(), "trace-1");

        ArgumentCaptor<BindAccountRolesCommand> commandCaptor =
                ArgumentCaptor.forClass(BindAccountRolesCommand.class);
        verify(authServiceClient).bindAccountRoles(eq(9001L), commandCaptor.capture(), eq("trace-1"));
        BindAccountRolesCommand command = commandCaptor.getValue();
        assertThat(command.staffId()).isEqualTo(20L);
        assertThat(command.departmentId()).isEqualTo(10L);
        assertThat(command.profileId()).isEqualTo(30L);
        verify(staffRepository).saveAndFlush(staffCaptor.capture());
        StaffProfile savedStaff = staffCaptor.getValue();
        assertThat(savedStaff.getAuthAccountId()).isEqualTo(9001L);
        assertThat(savedStaff.getAccountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        assertThat(savedStaff.getBindingFailureReason()).isNull();
    }

    @Test
    void createStaffReturnsFinalBindingStatusWhenAuthServiceSucceeds() {
        StaffRequest request = staffRequest();
        request.setAuthAccountId(9012L);
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");
        request.setTenant("default");
        Department department = department(10L);

        when(staffRepository.existsByStaffNo("DOC-001")).thenReturn(false);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.save(any(StaffProfile.class))).thenAnswer(invocation -> {
            StaffProfile staff = invocation.getArgument(0);
            setId(staff, 20L);
            return staff;
        });
        when(staffRepository.existsByAuthAccountIdAndIdNot(9012L, 20L)).thenReturn(false);

        StaffResponse response = service.createStaff(request, adminUser(), "trace-13");

        ArgumentCaptor<BindAccountRolesCommand> commandCaptor =
                ArgumentCaptor.forClass(BindAccountRolesCommand.class);
        verify(authServiceClient).bindAccountRoles(eq(9012L), commandCaptor.capture(), eq("trace-13"));
        BindAccountRolesCommand command = commandCaptor.getValue();
        assertThat(command.staffId()).isEqualTo(20L);
        assertThat(command.departmentId()).isEqualTo(10L);
        assertThat(command.profileId()).isNull();
        assertThat(response.authAccountId()).isEqualTo(9012L);
        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        assertThat(response.bindingFailureReason()).isNull();
    }

    @Test
    void updateDoctorRejectsNonDoctorRole() {
        DoctorRequest request = doctorRequest(StaffRole.NURSE);

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-2"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(doctorProfileRepository, never()).findById(30L);
        verify(staffRepository, never()).save(any());
    }

    @Test
    void updateDoctorBindsAccountWithExistingDoctorProfileId() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9002L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9002L, 20L)).thenReturn(false);

        DoctorDetailResponse response = service.updateDoctor(30L, request, adminUser(), "trace-3");

        ArgumentCaptor<BindAccountRolesCommand> commandCaptor =
                ArgumentCaptor.forClass(BindAccountRolesCommand.class);
        verify(authServiceClient).bindAccountRoles(eq(9002L), commandCaptor.capture(), eq("trace-3"));
        BindAccountRolesCommand command = commandCaptor.getValue();
        assertThat(command.staffId()).isEqualTo(20L);
        assertThat(command.departmentId()).isEqualTo(10L);
        assertThat(command.profileId()).isEqualTo(30L);
        assertThat(staff.getAuthAccountId()).isEqualTo(9002L);
        assertThat(staff.getAccountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        assertThat(response.staffId()).isEqualTo(20L);
    }

    @Test
    void updateStaffReturnsFinalBindingStatus() {
        StaffRequest request = staffRequest();
        request.setAuthAccountId(9010L);
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);

        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9010L, 20L)).thenReturn(false);

        StaffResponse response = service.updateStaff(20L, request, adminUser(), "trace-11");

        verify(authServiceClient).bindAccountRoles(eq(9010L), any(), eq("trace-11"));
        assertThat(response.authAccountId()).isEqualTo(9010L);
        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        assertThat(response.bindingFailureReason()).isNull();
    }

    @Test
    void updateStaffReturnsBindingFailureStatusWhenAuthServiceUnavailable() {
        StaffRequest request = staffRequest();
        request.setAuthAccountId(9011L);
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);

        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9011L, 20L)).thenReturn(false);
        doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE))
                .when(authServiceClient).bindAccountRoles(eq(9011L), any(), eq("trace-12"));

        StaffResponse response = service.updateStaff(20L, request, adminUser(), "trace-12");

        assertThat(response.authAccountId()).isEqualTo(9011L);
        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE);
        assertThat(response.bindingFailureReason()).isNotBlank();
    }

    @Test
    void createStaffReturnsBindingFailureStatusWhenAuthServiceUnavailable() {
        StaffRequest request = staffRequest();
        request.setAuthAccountId(9014L);
        request.setRoles(Set.of("ADMIN"));
        request.setDefaultRole("ADMIN");
        request.setTenant("default");
        Department department = department(10L);

        when(staffRepository.existsByStaffNo("DOC-001")).thenReturn(false);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.save(any(StaffProfile.class))).thenAnswer(invocation -> {
            StaffProfile staff = invocation.getArgument(0);
            setId(staff, 20L);
            return staff;
        });
        when(staffRepository.existsByAuthAccountIdAndIdNot(9014L, 20L)).thenReturn(false);
        doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE))
                .when(authServiceClient).bindAccountRoles(eq(9014L), any(), eq("trace-14"));

        StaffResponse response = service.createStaff(request, adminUser(), "trace-14");

        assertThat(response.authAccountId()).isEqualTo(9014L);
        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE);
        assertThat(response.bindingFailureReason()).isNotBlank();
    }

    @Test
    void updateDoctorRejectsAuthAccountAlreadyBoundToOtherStaff() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9003L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        Department department = department(10L);
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9003L, 20L)).thenReturn(true);

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-4"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);

        verify(authServiceClient, never()).bindAccountRoles(any(), any(), any());
    }

    @Test
    void updateDoctorMapsCommitTimeAuthAccountConflictBeforeCallingAuthService() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9008L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9008L, 20L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("uk_staff_profile_auth_account"))
                .when(staffRepository).flush();

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-9"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);

        verify(authServiceClient, never()).bindAccountRoles(any(), any(), any());
    }

    @Test
    void updateDoctorBindsAccountBeforeReturnWhenTransactionSynchronizationIsActive() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9009L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9009L, 20L)).thenReturn(false);

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.updateDoctor(30L, request, adminUser(), "trace-10");
            assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(authServiceClient).bindAccountRoles(eq(9009L), any(), eq("trace-10"));
        assertThat(staff.getAccountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
    }

    @Test
    void updateDoctorRejectsMissingRolesBeforeBindingAccount() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9006L);
        request.setDefaultRole("DOCTOR");
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department(10L)));

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-7"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(staffRepository, never()).existsByAuthAccountIdAndIdNot(any(), any());
        verify(authServiceClient, never()).bindAccountRoles(any(), any(), any());
    }

    @Test
    void updateDoctorRejectsBlankDefaultRoleBeforeBindingAccount() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9007L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole(" ");
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department(10L)));

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-8"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(staffRepository, never()).existsByAuthAccountIdAndIdNot(any(), any());
        verify(authServiceClient, never()).bindAccountRoles(any(), any(), any());
    }

    @Test
    void updateDoctorRejectsStaffNoAlreadyUsedByOtherStaffBeforeBindingAccount() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9005L);
        StaffProfile staff = staff(20L);
        StaffProfile existing = staff(21L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(staffRepository.findByStaffNo("DOC-001")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.updateDoctor(30L, request, adminUser(), "trace-6"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STATE_CONFLICT);

        verify(departmentRepository, never()).findById(any());
        verify(authServiceClient, never()).bindAccountRoles(any(), any(), any());
    }

    @Test
    void updateDoctorRecordsRetryableBindingFailureWhenAuthServiceUnavailable() {
        DoctorRequest request = doctorRequest(StaffRole.DOCTOR);
        request.setAuthAccountId(9004L);
        request.setRoles(Set.of("DOCTOR"));
        request.setDefaultRole("DOCTOR");
        request.setTenant("default");
        Department department = department(10L);
        StaffProfile staff = staff(20L);
        DoctorProfile doctor = doctor(30L, 20L);

        when(doctorProfileRepository.findById(30L)).thenReturn(Optional.of(doctor));
        when(staffRepository.findById(20L)).thenReturn(Optional.of(staff));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9004L, 20L)).thenReturn(false);
        doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE))
                .when(authServiceClient).bindAccountRoles(eq(9004L), any(), eq("trace-5"));

        service.updateDoctor(30L, request, adminUser(), "trace-5");

        assertThat(staff.getAuthAccountId()).isEqualTo(9004L);
        assertThat(staff.getAccountBindingStatus()).isEqualTo(AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE);
        assertThat(staff.getBindingFailureReason()).isNotBlank();
    }

    @Test
    void nonAdminCannotMaintainStaffOrDoctorProfilesBeforeRepositoryLookup() {
        DoctorRequest doctorRequest = doctorRequest(StaffRole.DOCTOR);
        StaffRequest staffRequest = staffRequest();

        assertThatThrownBy(() -> service.createDoctor(doctorRequest, doctorUser(), "trace-auth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.updateDoctor(30L, doctorRequest, doctorUser(), "trace-auth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.createStaff(staffRequest, doctorUser(), "trace-auth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.updateStaff(20L, staffRequest, doctorUser(), "trace-auth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.disableStaff(20L, "越权停用", doctorUser(), "trace-auth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(staffRepository, never()).findById(any());
        verify(staffRepository, never()).existsByStaffNo(any());
        verify(doctorProfileRepository, never()).findById(any());
        verify(departmentRepository, never()).findById(any());
    }

    private DoctorRequest doctorRequest(StaffRole role) {
        DoctorRequest request = new DoctorRequest();
        applyStaffRequestFields(request, role);
        request.setSpecialty("心内科");
        request.setIntroduction("擅长心血管常见病");
        request.setRegistrationFee(new BigDecimal("25.00"));
        request.setConsultationCapacity(30);
        request.setCanRegister(true);
        return request;
    }

    private StaffRequest staffRequest() {
        StaffRequest request = new StaffRequest();
        applyStaffRequestFields(request, StaffRole.ADMIN);
        return request;
    }

    private void applyStaffRequestFields(StaffRequest request, StaffRole role) {
        request.setStaffNo("DOC-001");
        request.setName("王医生");
        request.setStaffRole(role);
        request.setDepartmentId(10L);
        request.setTitle("主任医师");
        request.setPhone("13900000000");
        request.setStatus(StaffStatus.ACTIVE);
    }

    private Department department(Long id) {
        Department department = new Department();
        setId(department, id);
        department.setCode("CARD");
        department.setName("心内科");
        department.setDepartmentType(DepartmentType.CLINICAL);
        department.setStatus(CatalogStatus.ENABLED);
        return department;
    }

    private StaffProfile staff(Long id) {
        StaffProfile staff = new StaffProfile();
        setId(staff, id);
        staff.setStaffNo("DOC-OLD");
        staff.setName("旧医生");
        staff.setStaffRole(StaffRole.DOCTOR);
        staff.setDepartmentId(10L);
        staff.setDepartmentName("心内科");
        staff.setStatus(StaffStatus.ACTIVE);
        staff.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        return staff;
    }

    private DoctorProfile doctor(Long id, Long staffId) {
        DoctorProfile doctor = new DoctorProfile();
        setId(doctor, id);
        doctor.setStaffId(staffId);
        return doctor;
    }

    private CurrentUserInfo adminUser() {
        return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null,
                900L, 10L, null, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                901L, 10L, 30L, "default", 1L, 1L);
    }

    private void setId(Object entity, Long id) {
        try {
            Field field = entity.getClass().getSuperclass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}

package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DepartmentType;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.DoctorSchedule;
import com.neusoft.cloudclinic.catalog.domain.ScheduleStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewRequest;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleRequest;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorScheduleRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduleApplicationServiceTest {

    private final DoctorScheduleRepository scheduleRepository = mock(DoctorScheduleRepository.class);
    private final DoctorProfileRepository doctorProfileRepository = mock(DoctorProfileRepository.class);
    private final StaffProfileRepository staffProfileRepository = mock(StaffProfileRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final ScheduleApplicationService service = new ScheduleApplicationService(
            scheduleRepository, doctorProfileRepository, staffProfileRepository, departmentRepository);

    @Test
    void reservePreviewReturnsUnavailableWhenScheduleDoesNotExist() {
        when(scheduleRepository.findById(99L)).thenReturn(Optional.empty());

        ReservePreviewResponse response = service.reservePreview(99L, request());

        assertThat(response.available()).isFalse();
        assertThat(response.unavailableReason()).isEqualTo("排班不存在");
        assertThat(response.schedule()).isNull();
        verify(departmentRepository, never()).findById(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void reservePreviewReturnsAvailableSnapshotWithoutReducingQuota() {
        DoctorSchedule schedule = schedule(1L, ScheduleStatus.OPEN, 9);
        Department department = department(10L, CatalogStatus.ENABLED);
        DoctorProfile doctor = doctor(20L, 30L, true);
        StaffProfile staff = staff(30L, StaffStatus.ACTIVE);

        when(scheduleRepository.findById(1L)).thenReturn(Optional.of(schedule));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(doctorProfileRepository.findById(20L)).thenReturn(Optional.of(doctor));
        when(staffProfileRepository.findById(30L)).thenReturn(Optional.of(staff));

        ReservePreviewResponse response = service.reservePreview(1L, request());

        assertThat(response.available()).isTrue();
        assertThat(response.unavailableReason()).isNull();
        assertThat(response.schedule().remainingQuota()).isEqualTo(9);
        assertThat(schedule.getRemainingQuota()).isEqualTo(9);
        verify(scheduleRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void reserveReturnsAvailableSnapshotAndReducesQuota() {
        DoctorSchedule schedule = schedule(1L, ScheduleStatus.OPEN, 9);
        Department department = department(10L, CatalogStatus.ENABLED);
        DoctorProfile doctor = doctor(20L, 30L, true);
        StaffProfile staff = staff(30L, StaffStatus.ACTIVE);

        when(scheduleRepository.findWithLockById(1L)).thenReturn(Optional.of(schedule));
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(doctorProfileRepository.findById(20L)).thenReturn(Optional.of(doctor));
        when(staffProfileRepository.findById(30L)).thenReturn(Optional.of(staff));

        var response = service.reserve(1L, request());

        assertThat(response.reserved()).isTrue();
        assertThat(response.unavailableReason()).isNull();
        assertThat(response.schedule().remainingQuota()).isEqualTo(8);
        assertThat(schedule.getRemainingQuota()).isEqualTo(8);
        assertThat(response.schedule().doctorProfileId()).isEqualTo(20L);
        assertThat(response.schedule().departmentName()).isEqualTo("内科");
    }

    @Test
    void reserveReturnsUnavailableWithoutReducingQuota() {
        DoctorSchedule schedule = schedule(1L, ScheduleStatus.OPEN, 0);
        when(scheduleRepository.findWithLockById(1L)).thenReturn(Optional.of(schedule));

        var response = service.reserve(1L, request());

        assertThat(response.reserved()).isFalse();
        assertThat(response.unavailableReason()).isEqualTo("剩余号源不足");
        assertThat(response.schedule().remainingQuota()).isZero();
        assertThat(schedule.getRemainingQuota()).isZero();
    }

    @Test
    void reservePreviewReturnsUnavailableForClosedOrExhaustedSchedule() {
        DoctorSchedule closed = schedule(1L, ScheduleStatus.SUSPENDED, 9);
        when(scheduleRepository.findById(1L)).thenReturn(Optional.of(closed));

        assertThat(service.reservePreview(1L, request()).unavailableReason()).isEqualTo("排班未开放");

        DoctorSchedule exhausted = schedule(2L, ScheduleStatus.OPEN, 0);
        when(scheduleRepository.findById(2L)).thenReturn(Optional.of(exhausted));

        assertThat(service.reservePreview(2L, request()).unavailableReason()).isEqualTo("剩余号源不足");
    }

    @Test
    void nonAdminCannotMaintainManualSchedulesBeforeRepositoryLookup() {
        ScheduleRequest request = new ScheduleRequest();
        request.setDoctorProfileId(20L);
        request.setDepartmentId(10L);
        request.setScheduleDate(LocalDate.now().plusDays(1));
        request.setTimeSlot(ScheduleTimeSlot.MORNING);
        request.setTotalQuota(20);

        assertThatThrownBy(() -> service.createSchedule(request, doctorUser()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.updateSchedule(1L, request, doctorUser()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(doctorProfileRepository, never()).findById(20L);
        verify(scheduleRepository, never()).findById(1L);
    }

    private ReservePreviewRequest request() {
        ReservePreviewRequest request = new ReservePreviewRequest();
        request.setPatientId(100L);
        request.setTenant("default");
        return request;
    }

    private DoctorSchedule schedule(Long id, ScheduleStatus status, int remainingQuota) {
        DoctorSchedule schedule = new DoctorSchedule();
        setId(schedule, id);
        schedule.setDoctorProfileId(20L);
        schedule.setStaffId(30L);
        schedule.setDoctorName("王医生");
        schedule.setDepartmentId(10L);
        schedule.setDepartmentName("内科");
        schedule.setScheduleDate(LocalDate.now().plusDays(1));
        schedule.setTimeSlot(ScheduleTimeSlot.MORNING);
        schedule.setTotalQuota(30);
        schedule.setRemainingQuota(remainingQuota);
        schedule.setRegistrationFee(new BigDecimal("25.00"));
        schedule.setStatus(status);
        return schedule;
    }

    private Department department(Long id, CatalogStatus status) {
        Department department = new Department();
        setId(department, id);
        department.setCode("DEPT-IM");
        department.setName("内科");
        department.setDepartmentType(DepartmentType.CLINICAL);
        department.setStatus(status);
        return department;
    }

    private DoctorProfile doctor(Long id, Long staffId, boolean canRegister) {
        DoctorProfile doctor = new DoctorProfile();
        setId(doctor, id);
        doctor.setStaffId(staffId);
        doctor.setCanRegister(canRegister);
        doctor.setRegistrationFee(new BigDecimal("25.00"));
        return doctor;
    }

    private StaffProfile staff(Long id, StaffStatus status) {
        StaffProfile staff = new StaffProfile();
        setId(staff, id);
        staff.setStaffNo("DOC-001");
        staff.setName("王医生");
        staff.setStaffRole(StaffRole.DOCTOR);
        staff.setDepartmentId(10L);
        staff.setDepartmentName("内科");
        staff.setStatus(status);
        return staff;
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                30L, 10L, 20L, "default", 1L, 1L);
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

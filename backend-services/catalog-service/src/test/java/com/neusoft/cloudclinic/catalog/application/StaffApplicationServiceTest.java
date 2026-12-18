package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.StaffRequest;
import com.neusoft.cloudclinic.catalog.infrastructure.auth.AuthServiceClient;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class StaffApplicationServiceTest {

    private static final CurrentUserInfo ADMIN = new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"),
            null, null, null, null, "default", 0L, 0L);

    @Mock
    private StaffProfileRepository staffRepository;
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private DoctorProfileRepository doctorProfileRepository;
    @Mock
    private AuthServiceClient authServiceClient;
    @Mock
    private StaffAccountBindingStateWriter bindingStateWriter;

    private StaffApplicationService service;

    @BeforeEach
    void setUp() {
        service = new StaffApplicationService(staffRepository, departmentRepository, doctorProfileRepository,
                authServiceClient, bindingStateWriter);
    }

    @Test
    void disableStaffRejectsBlankReasonWithoutCallingAuthService() {
        for (String reason : new String[] { null, "", "   " }) {
            BusinessException ex = catchThrowableOfType(BusinessException.class,
                    () -> service.disableStaff(5L, reason, ADMIN, "trace-1"));

            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
            assertThat(ex.getDetailMessage()).isEqualTo("停用原因不能为空");
        }
        verifyNoInteractions(authServiceClient);
        verifyNoInteractions(staffRepository);
    }

    @Test
    void disableStaffDisablesBoundAuthAccount() {
        StaffProfile staff = staff(5L);
        staff.setAuthAccountId(100L);
        staff.setTenant("tenant-a");
        when(staffRepository.findById(5L)).thenReturn(Optional.of(staff));

        var response = service.disableStaff(5L, "离职停用", ADMIN, "trace-1");

        assertThat(response.status()).isEqualTo(StaffStatus.INACTIVE);
        assertThat(response.accountBindingStatus()).isEqualTo(AccountBindingStatus.BOUND);
        verify(authServiceClient).disableAccount(eq(100L),
                argThat(cmd -> "离职停用".equals(cmd.reason()) && "tenant-a".equals(cmd.tenant())),
                eq("trace-1"));
    }

    @Test
    void createAuthAccountFailureRecordsRetryableStateInNewTransactionThenRethrowsOriginal() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        BusinessException original = new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1"))).thenThrow(original);

        BusinessException thrown = catchThrowableOfType(BusinessException.class,
                () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

        assertThat(thrown).isSameAs(original);
        verify(bindingStateWriter).recordBindingFailure(42L, AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE,
                ErrorCode.DOWNSTREAM_UNAVAILABLE.message());
        verify(authServiceClient, never()).disableAccount(anyLong(), any(), any());
    }

    @Test
    void createAuthAccountFailureRecordsBindFailureStateInNewTransactionThenRethrowsOriginal() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        BusinessException original = new BusinessException(ErrorCode.STATE_CONFLICT, "用户名已存在");
        when(authServiceClient.createStaffAccount(any(), eq("trace-1"))).thenThrow(original);

        BusinessException thrown = catchThrowableOfType(BusinessException.class,
                () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

        assertThat(thrown).isSameAs(original);
        verify(bindingStateWriter).recordBindingFailure(42L, AccountBindingStatus.ACCOUNT_BIND_FAILED,
                "用户名已存在");
        verify(authServiceClient, never()).disableAccount(anyLong(), any(), any());
    }

    @Test
    void createAuthAccountFailureKeepsOriginalExceptionWhenStateWriterFails() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        BusinessException original = new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1"))).thenThrow(original);
        doThrow(new BusinessException(ErrorCode.INTERNAL_ERROR, "writer failed"))
                .when(bindingStateWriter).recordBindingFailure(any(), any(), any());

        BusinessException thrown = catchThrowableOfType(BusinessException.class,
                () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

        assertThat(thrown).isSameAs(original);
        verify(bindingStateWriter).recordBindingFailure(42L, AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE,
                ErrorCode.DOWNSTREAM_UNAVAILABLE.message());
    }

    @Test
    void flushBindingConflictDisablesNewlyCreatedOrphanAccountAndRethrowsConflict() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1")))
                .thenReturn(new AuthServiceClient.CreatedStaffAccount(9001L, "new_nurse"));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 42L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("duplicate auth account"))
                .when(staffRepository).flush();

        BusinessException thrown = catchThrowableOfType(BusinessException.class,
                () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

        assertThat(thrown.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(thrown.getDetailMessage()).isEqualTo("账号已绑定其他员工");
        verify(authServiceClient).disableAccount(eq(9001L),
                argThat(cmd -> "catalog staff binding rollback compensation".equals(cmd.reason())
                        && "tenant-a".equals(cmd.tenant())),
                eq("trace-1"));
        verify(authServiceClient, times(1)).disableAccount(anyLong(), any(), any());
        verify(authServiceClient, never()).bindAccountRoles(anyLong(), any(), any());
    }

    @Test
    void compensationFailureDoesNotOverrideOriginalBindingException() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1")))
                .thenReturn(new AuthServiceClient.CreatedStaffAccount(9001L, "new_nurse"));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 42L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("duplicate auth account"))
                .when(staffRepository).flush();
        doThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE))
                .when(authServiceClient).disableAccount(anyLong(), any(), any());

        BusinessException thrown = catchThrowableOfType(BusinessException.class,
                () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

        assertThat(thrown.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(thrown.getDetailMessage()).isEqualTo("账号已绑定其他员工");
        verify(authServiceClient, times(1)).disableAccount(anyLong(), any(), any());
    }

    @Test
    void successfulBindingRegistersRollbackCompensationOnce() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1")))
                .thenReturn(new AuthServiceClient.CreatedStaffAccount(9001L, "new_nurse"));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 42L)).thenReturn(false);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.createStaff(staffRequest(), ADMIN, "trace-1");

            List<TransactionSynchronization> synchronizations =
                    TransactionSynchronizationManager.getSynchronizations();
            assertThat(synchronizations).hasSize(1);
            verify(authServiceClient, never()).disableAccount(anyLong(), any(), any());

            synchronizations.forEach(sync ->
                    sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            verify(authServiceClient, times(1)).disableAccount(eq(9001L),
                    argThat(cmd -> "catalog staff binding rollback compensation".equals(cmd.reason())
                            && "tenant-a".equals(cmd.tenant())),
                    eq("trace-1"));
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    void committedBindingDoesNotDisableCreatedAccount() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1")))
                .thenReturn(new AuthServiceClient.CreatedStaffAccount(9001L, "new_nurse"));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 42L)).thenReturn(false);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.createStaff(staffRequest(), ADMIN, "trace-1");

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));

            verify(authServiceClient, never()).disableAccount(anyLong(), any(), any());
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    void rollbackCallbackDoesNotDisableAccountTwiceAfterCatchCompensation() {
        prepareDepartmentAndStaffSave(42L);
        when(staffRepository.existsByStaffNo("S001")).thenReturn(false);
        when(authServiceClient.createStaffAccount(any(), eq("trace-1")))
                .thenReturn(new AuthServiceClient.CreatedStaffAccount(9001L, "new_nurse"));
        when(staffRepository.existsByAuthAccountIdAndIdNot(9001L, 42L)).thenReturn(false);
        doThrow(new DataIntegrityViolationException("duplicate auth account"))
                .when(staffRepository).flush();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            catchThrowableOfType(BusinessException.class,
                    () -> service.createStaff(staffRequest(), ADMIN, "trace-1"));

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            verify(authServiceClient, times(1)).disableAccount(anyLong(), any(), any());
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    private void prepareDepartmentAndStaffSave(Long staffId) {
        Department department = new Department();
        ReflectionTestUtils.setField(department, "id", 10L);
        department.setName("护理部");
        department.setStatus(CatalogStatus.ENABLED);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department));
        when(staffRepository.save(any(StaffProfile.class))).thenAnswer(invocation -> {
            StaffProfile saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", staffId);
            return saved;
        });
    }

    private StaffRequest staffRequest() {
        StaffRequest request = new StaffRequest();
        request.setStaffNo("S001");
        request.setName("新护士");
        request.setStaffRole(StaffRole.NURSE);
        request.setDepartmentId(10L);
        request.setAccountUsername("new_nurse");
        request.setAccountPassword("Secret#123");
        request.setRoles(Set.of("NURSE"));
        request.setDefaultRole("NURSE");
        request.setTenant("tenant-a");
        return request;
    }

    private StaffProfile staff(Long id) {
        StaffProfile staff = new StaffProfile();
        ReflectionTestUtils.setField(staff, "id", id);
        staff.setStaffNo("S005");
        staff.setName("护士长");
        staff.setStaffRole(StaffRole.NURSE);
        staff.setDepartmentId(10L);
        staff.setStatus(StaffStatus.ACTIVE);
        staff.setAccountBindingStatus(AccountBindingStatus.BOUND);
        return staff;
    }
}

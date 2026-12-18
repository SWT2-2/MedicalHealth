package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import java.lang.reflect.Method;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class StaffAccountBindingStateWriterTest {

    private final StaffProfileRepository staffRepository = mock(StaffProfileRepository.class);
    private final StaffAccountBindingStateWriter writer = new StaffAccountBindingStateWriter(staffRepository);

    @Test
    void recordBindingFailureRunsInRequiresNewTransaction() throws Exception {
        Method method = StaffAccountBindingStateWriter.class.getMethod("recordBindingFailure", Long.class,
                AccountBindingStatus.class, String.class);
        Transactional transactional = method.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }

    @Test
    void recordBindingFailurePersistsStateForExistingStaff() {
        StaffProfile staff = new StaffProfile();
        ReflectionTestUtils.setField(staff, "id", 42L);
        staff.setAccountBindingStatus(AccountBindingStatus.UNBOUND);
        when(staffRepository.findById(42L)).thenReturn(Optional.of(staff));

        writer.recordBindingFailure(42L, AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE, "下游服务不可用");

        assertThat(staff.getAccountBindingStatus()).isEqualTo(AccountBindingStatus.AUTH_TIMEOUT_RETRYABLE);
        assertThat(staff.getBindingFailureReason()).isEqualTo("下游服务不可用");
        verify(staffRepository).saveAndFlush(staff);
    }

    @Test
    void recordBindingFailureDoesNothingWhenStaffNotYetPersisted() {
        when(staffRepository.findById(42L)).thenReturn(Optional.empty());

        writer.recordBindingFailure(42L, AccountBindingStatus.ACCOUNT_BIND_FAILED, "冲突");

        verify(staffRepository, never()).saveAndFlush(any());
        verify(staffRepository, never()).save(any());
    }
}

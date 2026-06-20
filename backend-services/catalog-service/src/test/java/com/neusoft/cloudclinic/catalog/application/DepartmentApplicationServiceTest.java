package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.neusoft.cloudclinic.catalog.domain.DepartmentType;
import com.neusoft.cloudclinic.catalog.dto.DepartmentRequest;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DepartmentApplicationServiceTest {

    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final DepartmentApplicationService service = new DepartmentApplicationService(departmentRepository);

    @Test
    void nonAdminCannotMaintainDepartmentsBeforeRepositoryLookup() {
        DepartmentRequest request = request();

        assertThatThrownBy(() -> service.createDepartment(request, doctorUser()))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.updateDepartment(10L, request, doctorUser()))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(departmentRepository, never()).existsByCode("CARD");
        verify(departmentRepository, never()).findById(10L);
    }

    private DepartmentRequest request() {
        DepartmentRequest request = new DepartmentRequest();
        request.setCode("CARD");
        request.setName("心内科");
        request.setDepartmentType(DepartmentType.CLINICAL);
        return request;
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                30L, 10L, 20L, "default", 1L, 1L);
    }
}

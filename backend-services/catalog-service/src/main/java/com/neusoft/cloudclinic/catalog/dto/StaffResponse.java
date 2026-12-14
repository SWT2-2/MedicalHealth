package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.AccountBindingStatus;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;

public record StaffResponse(Long id, String staffNo, String name, StaffRole staffRole, Long departmentId,
        String departmentName, String title, String phone, StaffStatus status, Long authAccountId,
        AccountBindingStatus accountBindingStatus, String bindingFailureReason, String tenant, Long version,
        Long doctorProfileId) {
}

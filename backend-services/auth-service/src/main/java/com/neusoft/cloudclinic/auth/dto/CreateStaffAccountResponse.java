package com.neusoft.cloudclinic.auth.dto;

import java.util.Set;

public record CreateStaffAccountResponse(Long accountId, String username, Set<String> roles, String defaultRole,
        Long staffId, Long departmentId, Long profileId, String tenant) {
}

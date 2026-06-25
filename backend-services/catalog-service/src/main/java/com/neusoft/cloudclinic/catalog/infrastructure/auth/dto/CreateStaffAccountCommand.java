package com.neusoft.cloudclinic.catalog.infrastructure.auth.dto;

import java.util.Set;

public record CreateStaffAccountCommand(String username, String password, Set<String> roles, String defaultRole,
        Long staffId, Long departmentId, Long profileId, String tenant) {
}

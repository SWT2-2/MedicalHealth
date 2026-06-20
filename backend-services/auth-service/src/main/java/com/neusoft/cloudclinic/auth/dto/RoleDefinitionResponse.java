package com.neusoft.cloudclinic.auth.dto;

import java.util.List;

public record RoleDefinitionResponse(
        String roleCode,
        String roleName,
        String description,
        String roleType,
        boolean enabled,
        List<String> permissions) {
}

package com.neusoft.cloudclinic.auth.dto;

public record PermissionDefinitionResponse(
        String permissionCode,
        String permissionName,
        String description,
        String permissionType,
        String parentCode,
        Integer sortOrder,
        boolean enabled) {
}

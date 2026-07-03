package com.neusoft.cloudclinic.auth.dto;

import jakarta.validation.constraints.NotBlank;

public class DisableAccountRequest {

    @NotBlank
    private String reason;
    private String tenant;

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getTenant() {
        return tenant;
    }

    public void setTenant(String tenant) {
        this.tenant = tenant;
    }
}

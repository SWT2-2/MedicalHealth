package com.neusoft.cloudclinic.catalog.dto;

import jakarta.validation.constraints.NotBlank;

public class DisableStaffRequest {
    @NotBlank
    private String reason;

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}

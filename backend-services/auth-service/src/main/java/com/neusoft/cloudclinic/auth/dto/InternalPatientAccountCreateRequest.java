package com.neusoft.cloudclinic.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class InternalPatientAccountCreateRequest {

    @NotBlank
    private String authUsername;
    @NotBlank
    private String password;
    @NotNull
    private Long patientId;
    private String tenant;

    public String getAuthUsername() { return authUsername; }
    public void setAuthUsername(String authUsername) { this.authUsername = authUsername; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public Long getPatientId() { return patientId; }
    public void setPatientId(Long patientId) { this.patientId = patientId; }
    public String getTenant() { return tenant; }
    public void setTenant(String tenant) { this.tenant = tenant; }
}

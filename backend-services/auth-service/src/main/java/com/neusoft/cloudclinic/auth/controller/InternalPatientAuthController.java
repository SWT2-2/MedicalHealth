package com.neusoft.cloudclinic.auth.controller;

import com.neusoft.cloudclinic.auth.application.PatientInternalLoginService;
import com.neusoft.cloudclinic.auth.application.ServiceTokenGuard;
import com.neusoft.cloudclinic.auth.dto.InternalPatientAccountCreateRequest;
import com.neusoft.cloudclinic.auth.dto.InternalPatientAccountCreateResponse;
import com.neusoft.cloudclinic.auth.dto.InternalPatientLoginRequest;
import com.neusoft.cloudclinic.auth.dto.InternalPatientLoginResponse;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/internal/patient")
public class InternalPatientAuthController {

    private final PatientInternalLoginService patientInternalLoginService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalPatientAuthController(PatientInternalLoginService patientInternalLoginService,
            ServiceTokenGuard serviceTokenGuard) {
        this.patientInternalLoginService = patientInternalLoginService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping("/login")
    public Result<InternalPatientLoginResponse> login(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody InternalPatientLoginRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.patient.login", traceId);
        return Result.success(patientInternalLoginService.login(request));
    }

    @PostMapping("/accounts")
    public Result<InternalPatientAccountCreateResponse> createAccount(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody InternalPatientAccountCreateRequest request) {
        serviceTokenGuard.requireScope(authorization, "auth.patient.account.create", traceId);
        return Result.success(patientInternalLoginService.createPatientAccount(request));
    }
}

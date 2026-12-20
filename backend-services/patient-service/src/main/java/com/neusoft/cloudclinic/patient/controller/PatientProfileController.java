package com.neusoft.cloudclinic.patient.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.patient.application.PatientApplicationService;
import com.neusoft.cloudclinic.patient.dto.PatientMaskedProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileResponse;
import com.neusoft.cloudclinic.patient.dto.PatientProfileUpdateRequest;
import com.neusoft.cloudclinic.patient.dto.PatientWindowProfileRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class PatientProfileController {

    private final PatientApplicationService patientApplicationService;

    public PatientProfileController(PatientApplicationService patientApplicationService) {
        this.patientApplicationService = patientApplicationService;
    }

    @GetMapping("/api/patient/profile")
    public Result<PatientProfileResponse> getProfile(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(patientApplicationService.getProfile(currentUser));
    }

    @GetMapping("/api/patient/profile/search")
    public Result<List<PatientProfileResponse>> searchProfiles(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam String keyword) {
        return Result.success(patientApplicationService.searchProfiles(currentUser, keyword));
    }

    @PostMapping("/api/patient/profile/window")
    public Result<PatientProfileResponse> createWindowProfile(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody PatientWindowProfileRequest request) {
        return Result.success(patientApplicationService.createWindowProfile(currentUser, request));
    }

    @PutMapping("/api/patient/profile")
    public Result<PatientProfileResponse> updateProfile(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody PatientProfileUpdateRequest request) {
        return Result.success(patientApplicationService.updateProfile(currentUser, request));
    }

    @GetMapping({"/api/patients/me/masked", "/api/patient/profile/masked"})
    public Result<PatientMaskedProfileResponse> getMaskedProfile(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(patientApplicationService.getMaskedProfile(currentUser));
    }
}

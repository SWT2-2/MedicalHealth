package com.neusoft.cloudclinic.prescription.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.application.cdss.PrescriptionCdssApplicationService;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssPreviewRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dedicated controller for deterministic CDSS safety analysis and 24h chronopharmacology schedule.
 *
 * <p>Separate from {@link PrescriptionController} so existing controller constructor signatures and
 * tests remain completely unchanged.</p>
 */
@RestController
@RequestMapping
public class PrescriptionCdssController {

    private final PrescriptionCdssApplicationService cdssApplicationService;

    public PrescriptionCdssController(PrescriptionCdssApplicationService cdssApplicationService) {
        this.cdssApplicationService = cdssApplicationService;
    }

    @PostMapping("/api/prescriptions/cdss/preview")
    public Result<PrescriptionCdssResponse> preview(
            @CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody PrescriptionCdssPreviewRequest request) {
        return Result.success(cdssApplicationService.preview(currentUser, request));
    }

    @GetMapping("/api/prescriptions/{prescriptionId}/cdss")
    public Result<Object> getPrescriptionCdss(
            @CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long prescriptionId) {
        return Result.success(cdssApplicationService.getPrescriptionCdss(currentUser, prescriptionId));
    }
}

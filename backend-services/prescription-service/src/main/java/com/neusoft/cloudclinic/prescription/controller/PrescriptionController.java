package com.neusoft.cloudclinic.prescription.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.application.PrescriptionApplicationService;
import com.neusoft.cloudclinic.prescription.dto.ConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.CreateAiReviewRequest;
import com.neusoft.cloudclinic.prescription.dto.CreatePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionAiReviewResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.dto.WithdrawPrescriptionRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping
public class PrescriptionController {

    private final PrescriptionApplicationService prescriptionApplicationService;

    public PrescriptionController(PrescriptionApplicationService prescriptionApplicationService) {
        this.prescriptionApplicationService = prescriptionApplicationService;
    }

    @PostMapping({"/api/prescriptions", "/api/prescription/create"})
    public Result<PrescriptionResponse> createDraft(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody CreatePrescriptionDraftRequest request) {
        return Result.success(prescriptionApplicationService.createDraft(currentUser, request));
    }

    @GetMapping("/api/prescriptions/{prescriptionId}")
    public Result<PrescriptionResponse> getPrescription(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long prescriptionId) {
        return Result.success(prescriptionApplicationService.getPrescription(currentUser, prescriptionId));
    }

    @GetMapping({"/api/prescriptions/mine", "/api/prescription/list"})
    public Result<List<PrescriptionResponse>> listMine(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(prescriptionApplicationService.listMine(currentUser));
    }

    @GetMapping("/api/prescriptions/doctor/history")
    public Result<List<PrescriptionResponse>> listDoctorHistory(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) Long visitCaseId) {
        return Result.success(prescriptionApplicationService.listDoctorHistory(currentUser, patientId, visitCaseId));
    }

    @PostMapping({"/api/prescriptions/{prescriptionId}/ai-review", "/api/prescription/check"})
    public Result<PrescriptionAiReviewResponse> createAiReview(
            @CurrentUser CurrentUserInfo currentUser,
            @PathVariable(name = "prescriptionId", required = false) Long prescriptionId,
            @Valid @RequestBody CreateAiReviewRequest request) {
        Long targetPrescriptionId = prescriptionId == null ? request.prescriptionId() : prescriptionId;
        return Result.success(prescriptionApplicationService.createOrUpdateAiReview(currentUser,
                targetPrescriptionId, request));
    }

    @PostMapping("/api/prescriptions/{prescriptionId}/confirm")
    public Result<PrescriptionResponse> confirm(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long prescriptionId,
            @Valid @RequestBody ConfirmPrescriptionRequest request) {
        return Result.success(prescriptionApplicationService.confirm(currentUser, prescriptionId, request));
    }

    @PostMapping("/api/prescriptions/{prescriptionId}/withdraw")
    public Result<PrescriptionResponse> withdraw(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long prescriptionId,
            @RequestBody(required = false) WithdrawPrescriptionRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
        return Result.success(prescriptionApplicationService.withdraw(currentUser, prescriptionId, request,
                idempotencyKey, traceId));
    }
}

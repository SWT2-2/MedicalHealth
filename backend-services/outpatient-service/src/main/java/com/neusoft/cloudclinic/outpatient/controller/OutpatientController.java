package com.neusoft.cloudclinic.outpatient.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.outpatient.application.OutpatientApplicationService;
import com.neusoft.cloudclinic.outpatient.dto.AiSuggestionDraftResponse;
import com.neusoft.cloudclinic.outpatient.dto.ConfirmMedicalOrderRequest;
import com.neusoft.cloudclinic.outpatient.dto.CreateAiSuggestionDraftRequest;
import com.neusoft.cloudclinic.outpatient.dto.DiagnosisResponse;
import com.neusoft.cloudclinic.outpatient.dto.InitialConsultationResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalRecordHomeResponse;
import com.neusoft.cloudclinic.outpatient.dto.MedicalOrderResponse;
import com.neusoft.cloudclinic.outpatient.dto.SaveDiagnosisRequest;
import com.neusoft.cloudclinic.outpatient.dto.SaveInitialConsultationRequest;
import com.neusoft.cloudclinic.outpatient.dto.VisitCaseResponse;
import com.neusoft.cloudclinic.outpatient.dto.VisitOverviewResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/outpatient")
public class OutpatientController {

    private final OutpatientApplicationService outpatientApplicationService;

    public OutpatientController(OutpatientApplicationService outpatientApplicationService) {
        this.outpatientApplicationService = outpatientApplicationService;
    }

    @GetMapping("/visit-cases/{visitCaseId}")
    public Result<VisitCaseResponse> getVisitCase(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId) {
        return Result.success(outpatientApplicationService.getVisitCase(currentUser, visitCaseId));
    }

    @GetMapping("/visit-cases/{visitCaseId}/medical-record-home")
    public Result<MedicalRecordHomeResponse> getMedicalRecordHome(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId) {
        return Result.success(outpatientApplicationService.getMedicalRecordHome(currentUser, visitCaseId));
    }

    @GetMapping("/visit-cases/by-registration")
    public Result<VisitCaseResponse> getByRegistration(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam Long registrationId) {
        return Result.success(outpatientApplicationService.getByRegistration(currentUser, registrationId));
    }

    @GetMapping("/visit-overviews/mine")
    public Result<List<VisitOverviewResponse>> listMine(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(outpatientApplicationService.listMine(currentUser));
    }

    @GetMapping("/doctor/visit-overviews")
    public Result<List<VisitOverviewResponse>> listDoctorVisits(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(outpatientApplicationService.listDoctorVisits(currentUser));
    }

    @PutMapping("/visit-cases/{visitCaseId}/initial-consultation")
    public Result<InitialConsultationResponse> saveInitial(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId,
            @Valid @RequestBody SaveInitialConsultationRequest request) {
        return Result.success(outpatientApplicationService.saveInitial(currentUser, visitCaseId, request));
    }

    @PostMapping("/visit-cases/{visitCaseId}/diagnoses")
    public Result<DiagnosisResponse> saveDiagnosis(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId, @Valid @RequestBody SaveDiagnosisRequest request) {
        return Result.success(outpatientApplicationService.saveDiagnosis(currentUser, visitCaseId, request));
    }

    @PostMapping("/visit-cases/{visitCaseId}/ai-suggestions")
    public Result<AiSuggestionDraftResponse> createAiSuggestion(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId,
            @Valid @RequestBody CreateAiSuggestionDraftRequest request) {
        return Result.success(outpatientApplicationService.createAiSuggestionDraft(currentUser, visitCaseId, request));
    }

    @PostMapping("/visit-cases/{visitCaseId}/medical-orders/confirm")
    public Result<MedicalOrderResponse> confirmMedicalOrder(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ConfirmMedicalOrderRequest request) {
        return Result.success(outpatientApplicationService.confirmMedicalOrder(currentUser, visitCaseId, request,
                idempotencyKey));
    }
}

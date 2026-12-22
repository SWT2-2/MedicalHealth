package com.neusoft.cloudclinic.medicalrecord.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicalrecord.application.MedicalRecordApplicationService;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveCaseRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveChecklistRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveReadinessPreviewResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.CaseArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ClinicalGraphPreviewRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.GenerateMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordClinicalGraphResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordDraftResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordIntegrityResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordDraftRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MedicalRecordController {

    private final MedicalRecordApplicationService medicalRecordApplicationService;

    public MedicalRecordController(MedicalRecordApplicationService medicalRecordApplicationService) {
        this.medicalRecordApplicationService = medicalRecordApplicationService;
    }

    @PostMapping({"/api/medical-records/drafts/generate", "/api/medical-record/generate"})
    public Result<MedicalRecordDraftResponse> generate(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody GenerateMedicalRecordRequest request) {
        return Result.success(medicalRecordApplicationService.generateDraft(currentUser, request));
    }

    @PostMapping({"/api/medical-records/drafts/current", "/api/medical-record/draft/save"})
    public Result<MedicalRecordDraftResponse> saveDraft(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SaveMedicalRecordDraftRequest request) {
        return Result.success(medicalRecordApplicationService.saveManualDraft(currentUser, request, idempotencyKey));
    }

    @GetMapping({"/api/medical-records/drafts/current", "/api/medical-record/draft/current"})
    public Result<MedicalRecordDraftResponse> currentDraft(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam Long visitCaseId) {
        return Result.success(medicalRecordApplicationService.currentDraft(currentUser, visitCaseId));
    }

    @PostMapping({"/api/medical-records", "/api/medical-record/save"})
    public Result<MedicalRecordResponse> save(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SaveMedicalRecordRequest request) {
        return Result.success(medicalRecordApplicationService.saveConfirmed(currentUser, request, idempotencyKey));
    }

    @GetMapping({"/api/medical-records", "/api/medical-record/list"})
    public Result<List<MedicalRecordResponse>> list(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long visitCaseId,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) String patientKeyword) {
        return Result.success(medicalRecordApplicationService.list(currentUser, visitCaseId, patientId, patientKeyword));
    }

    @GetMapping("/api/medical-records/{recordId}")
    public Result<MedicalRecordResponse> detail(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long recordId) {
        return Result.success(medicalRecordApplicationService.detail(currentUser, recordId));
    }

    @GetMapping("/api/medical-record/detail")
    public Result<MedicalRecordResponse> detailCompat(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam("recordId") Long recordId) {
        return Result.success(medicalRecordApplicationService.detail(currentUser, recordId));
    }

    @GetMapping("/api/medical-records/{recordId}/integrity")
    public Result<MedicalRecordIntegrityResponse> integrity(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long recordId) {
        return Result.success(medicalRecordApplicationService.integrity(currentUser, recordId));
    }

    @GetMapping("/api/medical-records/{recordId}/clinical-graph")
    public Result<MedicalRecordClinicalGraphResponse> clinicalGraph(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long recordId) {
        return Result.success(medicalRecordApplicationService.clinicalGraph(currentUser, recordId));
    }

    @PostMapping("/api/medical-records/clinical-graph/preview")
    public Result<MedicalRecordClinicalGraphResponse> previewClinicalGraph(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody ClinicalGraphPreviewRequest request) {
        return Result.success(medicalRecordApplicationService.previewClinicalGraph(currentUser, request));
    }

    @GetMapping("/api/medical-records/visit-cases/{visitCaseId}/archive-status")
    public Result<ArchiveReadinessPreviewResponse> archiveStatus(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long visitCaseId) {
        return Result.success(medicalRecordApplicationService.archiveStatus(currentUser, visitCaseId));
    }

    @PostMapping("/api/case-archives/check")
    public Result<CaseArchiveResponse> check(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam Long visitCaseId,
            @RequestBody(required = false) ArchiveChecklistRequest checklist) {
        return Result.success(medicalRecordApplicationService.checkArchive(currentUser, visitCaseId, checklist));
    }

    @PostMapping("/api/case-archives/archive")
    public Result<CaseArchiveResponse> archive(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ArchiveCaseRequest request) {
        return Result.success(medicalRecordApplicationService.archive(currentUser, request, idempotencyKey));
    }
}

package com.neusoft.cloudclinic.medicalrecord.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.medicalrecord.application.MedicalRecordApplicationService;
import com.neusoft.cloudclinic.medicalrecord.dto.AiStreamCompletedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.AiSaveAndArchiveResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.ApplyAiFinalRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveReadinessPreviewResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordDraftResponse;
import com.neusoft.cloudclinic.medicalrecord.dto.UpdateArchiveReadinessRequest;
import com.neusoft.cloudclinic.medicalrecord.security.ServiceTokenGuard;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/medical-record")
public class InternalMedicalRecordController {

    private final MedicalRecordApplicationService medicalRecordApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalMedicalRecordController(MedicalRecordApplicationService medicalRecordApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.medicalRecordApplicationService = medicalRecordApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/visit-cases/{visitCaseId}/archive-readiness-preview")
    public Result<ArchiveReadinessPreviewResponse> previewArchiveReadiness(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "medical-record.ai.archive", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.requireActor(headers);
        return Result.success(medicalRecordApplicationService.previewArchiveReadiness(actor, visitCaseId));
    }

    @PostMapping("/ai-save-and-archive")
    public Result<AiSaveAndArchiveResponse> saveAndArchive(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiSaveAndArchiveRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-record.ai.archive", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(medicalRecordApplicationService.saveAndArchiveForAi(actor, request, idempotencyKey));
    }

    @PostMapping("/ai-final")
    public Result<MedicalRecordDraftResponse> applyAiFinal(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyAiFinalRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-record.draft.ai-final.write", traceId);
        return Result.success(medicalRecordApplicationService.applyAiFinal(request));
    }

    @PostMapping("/ai-stream-completed")
    public Result<MedicalRecordDraftResponse> applyAiStreamCompleted(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody AiStreamCompletedEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-record.draft.ai-final.write", traceId);
        return Result.success(medicalRecordApplicationService.applyAiStreamCompleted(request));
    }

    @PostMapping("/archive-readiness")
    public Result<Void> updateArchiveReadiness(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody UpdateArchiveReadinessRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-record.archive-readiness.write", traceId);
        medicalRecordApplicationService.updateArchiveReadiness(request);
        return Result.success(null);
    }
}

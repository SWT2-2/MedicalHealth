package com.neusoft.cloudclinic.outpatient.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.outpatient.application.OutpatientApplicationService;
import com.neusoft.cloudclinic.outpatient.dto.ApplyCaseArchivedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ApplyQueueChangedEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ApplyRegistrationPaidEventRequest;
import com.neusoft.cloudclinic.outpatient.dto.ClinicalBundleResponse;
import com.neusoft.cloudclinic.outpatient.dto.VisitCaseResponse;
import com.neusoft.cloudclinic.outpatient.security.ServiceTokenGuard;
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
@RequestMapping("/api/internal/outpatient")
public class InternalOutpatientController {

    private final OutpatientApplicationService outpatientApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalOutpatientController(OutpatientApplicationService outpatientApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.outpatientApplicationService = outpatientApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping("/registration-paid-events")
    public Result<VisitCaseResponse> applyRegistrationPaid(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyRegistrationPaidEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "outpatient.visit.apply-registration-paid", traceId);
        return Result.success(outpatientApplicationService.applyRegistrationPaid(request));
    }

    @PostMapping("/queue-changed-events")
    public Result<VisitCaseResponse> applyQueueChanged(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyQueueChangedEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "outpatient.visit.apply-queue-changed", traceId);
        return Result.success(outpatientApplicationService.applyQueueChanged(request));
    }

    @PostMapping("/case-archived-events")
    public Result<VisitCaseResponse> applyCaseArchived(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyCaseArchivedEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "outpatient.visit.apply-case-archived", traceId);
        return Result.success(outpatientApplicationService.applyCaseArchived(request));
    }

    @GetMapping("/visit-cases/{visitCaseId}")
    public Result<VisitCaseResponse> getVisitCase(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "outpatient.visit.read", traceId);
        return Result.success(outpatientApplicationService.getVisitCaseForService(visitCaseId));
    }

    @GetMapping("/visit-cases/{visitCaseId}/clinical-bundle")
    public Result<ClinicalBundleResponse> getClinicalBundle(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "outpatient.clinical.read", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.requireActor(headers);
        return Result.success(outpatientApplicationService.getClinicalBundle(visitCaseId, actor));
    }
}

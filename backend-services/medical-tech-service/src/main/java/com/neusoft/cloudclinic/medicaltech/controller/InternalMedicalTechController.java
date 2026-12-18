package com.neusoft.cloudclinic.medicaltech.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.medicaltech.application.MedicalTechApplicationService;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.medicaltech.dto.MedicalTechTaskResponse;
import com.neusoft.cloudclinic.medicaltech.dto.VisitFinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.security.ServiceTokenGuard;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/medical-tech")
public class InternalMedicalTechController {

    private final MedicalTechApplicationService medicalTechApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalMedicalTechController(MedicalTechApplicationService medicalTechApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.medicalTechApplicationService = medicalTechApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/visit-cases/{visitCaseId}/final-results")
    public Result<List<VisitFinalResultResponse>> getVisitFinalResults(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "medical-tech.result.read", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.requireActor(headers);
        return Result.success(medicalTechApplicationService.getVisitFinalResults(visitCaseId, actor));
    }

    @PostMapping("/payment-succeeded-events")
    public Result<MedicalTechTaskResponse> applyPaymentSucceeded(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyPaymentSucceededEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-tech.task.apply-payment-succeeded", traceId);
        return Result.success(medicalTechApplicationService.applyPaymentSucceeded(request));
    }

    @PostMapping("/refund-terminal-events")
    public Result<MedicalTechTaskResponse> applyRefundTerminal(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyRefundTerminalEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "medical-tech.refund.apply-terminal", traceId);
        return Result.success(medicalTechApplicationService.applyRefundTerminal(request));
    }
}

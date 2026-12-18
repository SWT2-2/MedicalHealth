package com.neusoft.cloudclinic.registration.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.registration.application.RegistrationApplicationService;
import com.neusoft.cloudclinic.registration.dto.AiCreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.AiRegistrationResult;
import com.neusoft.cloudclinic.registration.dto.ApplyPaymentSucceededRequest;
import com.neusoft.cloudclinic.registration.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.registration.dto.CompleteRegistrationVisitRequest;
import com.neusoft.cloudclinic.registration.dto.RegistrationResponse;
import com.neusoft.cloudclinic.registration.security.ServiceTokenGuard;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/registration")
public class InternalRegistrationController {

    private final RegistrationApplicationService registrationApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalRegistrationController(RegistrationApplicationService registrationApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.registrationApplicationService = registrationApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping("/ai-create")
    public Result<AiRegistrationResult> createForAi(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiCreateRegistrationRequest request) {
        serviceTokenGuard.requireScope(authorization, "registration.ai.create", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(registrationApplicationService.createForAi(actor, request, idempotencyKey, traceId));
    }

    @PostMapping("/payments/succeeded")
    public Result<RegistrationResponse> applyPaymentSucceeded(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyPaymentSucceededRequest request) {
        serviceTokenGuard.requireScope(authorization, "registration.payment.apply", traceId);
        return Result.success(registrationApplicationService.applyPaymentSucceeded(request));
    }

    @PostMapping("/visits/completed")
    public Result<RegistrationResponse> completeRegistrationVisit(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody CompleteRegistrationVisitRequest request) {
        serviceTokenGuard.requireScope(authorization, "registration.visit.complete", traceId);
        return Result.success(registrationApplicationService.completeRegistrationVisit(request));
    }

    @PostMapping("/refund-terminal-events")
    public Result<RegistrationResponse> applyRefundTerminal(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyRefundTerminalEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "registration.refund.apply-terminal", traceId);
        return Result.success(registrationApplicationService.applyRefundTerminal(request));
    }
}

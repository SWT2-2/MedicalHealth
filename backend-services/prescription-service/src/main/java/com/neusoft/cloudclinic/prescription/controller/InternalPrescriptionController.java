package com.neusoft.cloudclinic.prescription.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.prescription.application.PrescriptionApplicationService;
import com.neusoft.cloudclinic.prescription.dto.AiConfirmPrescriptionRequest;
import com.neusoft.cloudclinic.prescription.dto.AiPrescriptionDraftResult;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionDraftRequest;
import com.neusoft.cloudclinic.prescription.dto.AiSavePrescriptionReviewRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyPaymentSucceededEventRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyReturnCompletedEventRequest;
import com.neusoft.cloudclinic.prescription.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionAiReviewResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionResponse;
import com.neusoft.cloudclinic.prescription.security.ServiceTokenGuard;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/prescription")
public class InternalPrescriptionController {

    private final PrescriptionApplicationService prescriptionApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalPrescriptionController(PrescriptionApplicationService prescriptionApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.prescriptionApplicationService = prescriptionApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/by-visit/{visitCaseId}")
    public Result<List<PrescriptionResponse>> listByVisit(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "prescription.read", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.requireActor(headers);
        return Result.success(prescriptionApplicationService.listByVisitForAi(actor, visitCaseId));
    }

    @PostMapping("/ai-save-draft")
    public Result<AiPrescriptionDraftResult> saveAiDraft(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiSavePrescriptionDraftRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.ai.save", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(prescriptionApplicationService.saveAiDraft(actor, request, idempotencyKey));
    }

    @PostMapping("/ai-save-review")
    public Result<PrescriptionAiReviewResponse> saveAiReview(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiSavePrescriptionReviewRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.ai.save", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(prescriptionApplicationService.saveAiReview(actor, request, idempotencyKey));
    }

    @PostMapping("/ai-confirm")
    public Result<PrescriptionResponse> confirmAi(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiConfirmPrescriptionRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.ai.save", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(prescriptionApplicationService.confirmAi(actor, request, idempotencyKey));
    }

    @PostMapping("/payment-succeeded-events")
    public Result<PrescriptionResponse> applyPaymentSucceeded(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyPaymentSucceededEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.payment.apply-succeeded", traceId);
        return Result.success(prescriptionApplicationService.applyPaymentSucceeded(request));
    }

    @PostMapping("/refund-terminal-events")
    public Result<PrescriptionResponse> applyRefundTerminal(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyRefundTerminalEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.refund.apply-terminal", traceId);
        return Result.success(prescriptionApplicationService.applyRefundTerminal(request));
    }

    @PostMapping("/pharmacy-return-completed-events")
    public Result<PrescriptionResponse> applyPharmacyReturnCompleted(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody ApplyPharmacyReturnCompletedEventRequest request) {
        serviceTokenGuard.requireScope(authorization, "prescription.pharmacy-return.apply-completed", traceId);
        return Result.success(prescriptionApplicationService.applyPharmacyReturnCompleted(request));
    }

    @PostMapping("/compensations/{prescriptionId}/retry-withdraw")
    public Result<PrescriptionResponse> retryWithdrawCompensation(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable Long prescriptionId) {
        serviceTokenGuard.requireScope(authorization, "prescription.compensation.retry", traceId);
        return Result.success(prescriptionApplicationService.retryWithdrawCompensation(prescriptionId));
    }
}

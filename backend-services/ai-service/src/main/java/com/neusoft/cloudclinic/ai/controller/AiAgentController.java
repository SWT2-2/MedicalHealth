package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.agent.AiAgentResponse;
import com.neusoft.cloudclinic.ai.agent.MedicalRecordAgentService;
import com.neusoft.cloudclinic.ai.agent.PrescriptionAgentService;
import com.neusoft.cloudclinic.ai.agent.TriageAgentService;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordAssistRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionAssistRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.TriageChatRequest;
import com.neusoft.cloudclinic.ai.dto.TriageConfirmRequest;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 3 AI agent HTTP entry points (T4-1 / T4-2 / T4-3).
 *
 * <p>Endpoints: T4-1 {@code /triage/chat} + {@code /triage/confirm}, T4-2
 * {@code /prescription/assist} + {@code /prescription/confirm}, T4-3 {@code /medical-record/assist}
 * + {@code /medical-record/confirm}.</p>
 *
 * <p>Every confirmation endpoint ({@code triage}, {@code prescription}, {@code medical-record})
 * requires an explicit {@code Idempotency-Key} header in addition to the one-time
 * {@code confirmationToken}; the assist/chat endpoints intentionally have no idempotency requirement
 * because every turn is a new audited interaction and the write only happens on confirmation.</p>
 */
@RestController
@RequestMapping("/api/ai/agent")
public class AiAgentController {

    private final TriageAgentService triageAgentService;
    private final PrescriptionAgentService prescriptionAgentService;
    private final MedicalRecordAgentService medicalRecordAgentService;

    public AiAgentController(TriageAgentService triageAgentService,
            PrescriptionAgentService prescriptionAgentService,
            MedicalRecordAgentService medicalRecordAgentService) {
        this.triageAgentService = triageAgentService;
        this.prescriptionAgentService = prescriptionAgentService;
        this.medicalRecordAgentService = medicalRecordAgentService;
    }

    @PostMapping("/triage/chat")
    public Result<AiAgentResponse> triageChat(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody TriageChatRequest request) {
        return Result.success(triageAgentService.chat(currentUser, request, traceId));
    }

    @PostMapping("/triage/confirm")
    public Result<AiAgentResponse> triageConfirm(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody TriageConfirmRequest request) {
        return Result.success(triageAgentService.confirm(currentUser, request, idempotencyKey, traceId));
    }

    @PostMapping("/prescription/assist")
    public Result<AiAgentResponse> prescriptionAssist(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody PrescriptionAssistRequest request) {
        return Result.success(prescriptionAgentService.assist(currentUser, request, traceId));
    }

    @PostMapping("/prescription/confirm")
    public Result<AiAgentResponse> prescriptionConfirm(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody PrescriptionConfirmRequest request) {
        return Result.success(prescriptionAgentService.confirm(currentUser, request, idempotencyKey, traceId));
    }

    @GetMapping("/medical-record/rules")
    public Result<List<Map<String, Object>>> medicalRecordRules(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(medicalRecordAgentService.listRules(currentUser));
    }

    @PostMapping("/medical-record/assist")
    public Result<AiAgentResponse> medicalRecordAssist(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody MedicalRecordAssistRequest request) {
        return Result.success(medicalRecordAgentService.assist(currentUser, request, traceId));
    }

    @PostMapping("/medical-record/confirm")
    public Result<AiAgentResponse> medicalRecordConfirm(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody MedicalRecordConfirmRequest request) {
        return Result.success(medicalRecordAgentService.confirm(currentUser, request, idempotencyKey, traceId));
    }
}

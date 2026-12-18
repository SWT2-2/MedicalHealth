package com.neusoft.cloudclinic.patient.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.InternalActorHeaders;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.patient.application.PatientApplicationService;
import com.neusoft.cloudclinic.patient.application.PreConsultationApplicationService;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnRequest;
import com.neusoft.cloudclinic.patient.dto.AiAgentTurnResponse;
import com.neusoft.cloudclinic.patient.dto.BindPreConsultationRequest;
import com.neusoft.cloudclinic.patient.dto.InternalDoctorInitialSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.InternalPatientSummaryResponse;
import com.neusoft.cloudclinic.patient.dto.PreConsultationSessionResponse;
import com.neusoft.cloudclinic.patient.dto.ValidatePreConsultationBindableResponse;
import com.neusoft.cloudclinic.patient.security.ServiceTokenGuard;
import io.jsonwebtoken.Claims;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/patient")
public class InternalPatientController {

    private final PatientApplicationService patientApplicationService;
    private final PreConsultationApplicationService preConsultationApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalPatientController(PatientApplicationService patientApplicationService,
            PreConsultationApplicationService preConsultationApplicationService, ServiceTokenGuard serviceTokenGuard) {
        this.patientApplicationService = patientApplicationService;
        this.preConsultationApplicationService = preConsultationApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/{patientId}/summary")
    public Result<InternalPatientSummaryResponse> getPatientSummary(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long patientId) {
        serviceTokenGuard.requireScope(authorization, "patient.summary.read", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.fromHeaders(headers);
        return Result.success(patientApplicationService.getInternalSummary(patientId, actor));
    }

    @PostMapping("/pre-consultations/bind-registration")
    public Result<PreConsultationSessionResponse> bindRegistration(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody BindPreConsultationRequest request) {
        Claims claims = serviceTokenGuard.requireScope(authorization, "patient.preconsultation.bind", traceId);
        return Result.success(preConsultationApplicationService.bindRegistration(request, claims.getSubject()));
    }

    @PostMapping("/pre-consultations/bind-visit")
    public Result<PreConsultationSessionResponse> bindVisit(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @Valid @RequestBody BindPreConsultationRequest request) {
        Claims claims = serviceTokenGuard.requireScope(authorization, "patient.preconsultation.bind", traceId);
        return Result.success(preConsultationApplicationService.bindVisit(request, claims.getSubject()));
    }

    @GetMapping("/pre-consultations/registrations/{registrationId}/summary")
    public Result<InternalDoctorInitialSummaryResponse> getByRegistration(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable Long registrationId) {
        serviceTokenGuard.requireScope(authorization, "patient.summary.read", traceId);
        return Result.success(preConsultationApplicationService.getDoctorInitialSummaryByRegistration(registrationId));
    }

    @GetMapping("/pre-consultations/visit-cases/{visitCaseId}/summary")
    public Result<InternalDoctorInitialSummaryResponse> getByVisitCase(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader HttpHeaders headers,
            @PathVariable Long visitCaseId) {
        serviceTokenGuard.requireScope(authorization, "patient.summary.read", traceId);
        InternalActorEnvelope actor = InternalActorHeaders.fromHeaders(headers);
        return Result.success(preConsultationApplicationService.getDoctorInitialSummaryByVisitCase(visitCaseId,
                actor));
    }

    @GetMapping("/pre-consultations/{sessionId}/validate-bindable")
    public Result<ValidatePreConsultationBindableResponse> validateBindable(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable Long sessionId,
            @RequestParam Long patientId) {
        serviceTokenGuard.requireScope(authorization, "patient.summary.read", traceId);
        return Result.success(preConsultationApplicationService.validateBindable(sessionId, patientId));
    }

    @PostMapping("/pre-consultations/ai-turn")
    public Result<AiAgentTurnResponse> recordAiTurn(
            @RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader HttpHeaders headers,
            @Valid @RequestBody AiAgentTurnRequest request) {
        serviceTokenGuard.requireScope(authorization, "patient.preconsultation.write", traceId);
        InternalActorEnvelope actor = request.actor() != null ? request.actor()
                : InternalActorHeaders.requireActor(headers);
        return Result.success(preConsultationApplicationService.recordAiAgentTurn(actor, request, idempotencyKey));
    }
}

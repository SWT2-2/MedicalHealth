package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamSessionResponse;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BusinessAiStreamController {

    private final AiApplicationService aiApplicationService;

    public BusinessAiStreamController(AiApplicationService aiApplicationService) {
        this.aiApplicationService = aiApplicationService;
    }

    @PostMapping({
            "/api/triage/consult/stream",
            "/api/outpatient/ai-suggestions/stream",
            "/api/prescription/check/stream",
            "/api/medical-record/generate/stream",
            "/api/medical-tech/ai-preliminary-reports/stream"
    })
    public Result<AiStreamSessionResponse> createBusinessStream(
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AiStreamCreateRequest request,
            HttpServletRequest servletRequest) {
        return Result.success(aiApplicationService.createStreamSession(currentUser,
                withScenarioFallback(request, servletRequest.getRequestURI()), idempotencyKey));
    }

    private AiStreamCreateRequest withScenarioFallback(AiStreamCreateRequest request, String path) {
        if (request.scenario() != null) {
            return request;
        }
        return new AiStreamCreateRequest(defaultScenario(path), request.businessType(), request.businessId(),
                request.patientId(), request.operatorStaffId(), request.input(), request.streamMode(),
                request.ragEnabled(), request.promptVersion(), request.clientRequestId());
    }

    private AiScenario defaultScenario(String path) {
        if (path.contains("/prescription/")) {
            return AiScenario.PRESCRIPTION_REVIEW;
        }
        if (path.contains("/medical-record/")) {
            return AiScenario.MEDICAL_RECORD_DRAFT;
        }
        if (path.contains("/medical-tech/")) {
            return AiScenario.EXAMINATION_REPORT_ASSIST;
        }
        if (path.contains("/outpatient/")) {
            return AiScenario.ORDER_SUGGESTION;
        }
        return AiScenario.TRIAGE;
    }
}

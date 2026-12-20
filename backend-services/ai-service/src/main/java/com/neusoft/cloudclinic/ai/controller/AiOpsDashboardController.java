package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.application.AiOpsDashboardService;
import com.neusoft.cloudclinic.ai.dto.AiAnomalyDetectionResponse;
import com.neusoft.cloudclinic.ai.dto.AiOpsDashboardResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 4A AI operations cockpit entry point ({@code GET /api/ai/ops/dashboard}).
 *
 * <p>The route stays under the existing {@code /api/ai/**} gateway mapping, so no gateway change is
 * required. Only {@code ADMIN} and {@code ROOT} may read the aggregated operational data: it spans
 * every patient interaction record, the drug safety rule base and the infrastructure governance
 * state, which is strictly back-office information.</p>
 */
@RestController
@RequestMapping("/api/ai/ops")
public class AiOpsDashboardController {

    static final String FORBIDDEN_MESSAGE = "only ADMIN or ROOT roles can read the AI ops dashboard";

    private final AiOpsDashboardService aiOpsDashboardService;

    public AiOpsDashboardController(AiOpsDashboardService aiOpsDashboardService) {
        this.aiOpsDashboardService = aiOpsDashboardService;
    }

    @GetMapping("/dashboard")
    public Result<AiOpsDashboardResponse> dashboard(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        requireAdminOrRoot(currentUser);
        return Result.success(aiOpsDashboardService.getDashboard(traceId));
    }

    @GetMapping("/anomaly-detection")
    public Result<AiAnomalyDetectionResponse> anomalyDetection(@CurrentUser CurrentUserInfo currentUser) {
        requireAdminOrRoot(currentUser);
        return Result.success(aiOpsDashboardService.getAnomalyDetection());
    }

    private void requireAdminOrRoot(CurrentUserInfo currentUser) {
        String role = currentUser == null ? null : currentUser.getActiveRole();
        if (!"ADMIN".equals(role) && !"ROOT".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
    }
}

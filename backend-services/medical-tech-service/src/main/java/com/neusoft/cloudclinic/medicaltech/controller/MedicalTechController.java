package com.neusoft.cloudclinic.medicaltech.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicaltech.application.MedicalTechApplicationService;
import com.neusoft.cloudclinic.medicaltech.domain.MedicalTechTaskType;
import com.neusoft.cloudclinic.medicaltech.dto.AiPreliminaryReportResponse;
import com.neusoft.cloudclinic.medicaltech.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateAiPreliminaryReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.CreateFinalResultRequest;
import com.neusoft.cloudclinic.medicaltech.dto.FinalResultResponse;
import com.neusoft.cloudclinic.medicaltech.dto.ImageAiAnalysisResponse;
import com.neusoft.cloudclinic.medicaltech.dto.MedicalTechTaskResponse;
import com.neusoft.cloudclinic.medicaltech.dto.RequestAiReportRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiAnalysisRequest;
import com.neusoft.cloudclinic.medicaltech.dto.ReviewAiReportRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/medical-tech")
public class MedicalTechController {

    private final MedicalTechApplicationService medicalTechApplicationService;

    public MedicalTechController(MedicalTechApplicationService medicalTechApplicationService) {
        this.medicalTechApplicationService = medicalTechApplicationService;
    }

    @GetMapping("/tasks/{taskId}")
    public Result<MedicalTechTaskResponse> getTask(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.getTask(currentUser, taskId));
    }

    @GetMapping("/tasks/mine")
    public Result<List<MedicalTechTaskResponse>> listMine(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(medicalTechApplicationService.listMine(currentUser));
    }

    @GetMapping("/tasks")
    public Result<List<MedicalTechTaskResponse>> listByType(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam MedicalTechTaskType taskType) {
        return Result.success(medicalTechApplicationService.listByType(currentUser, taskType));
    }

    @GetMapping("/visit-results")
    public Result<List<MedicalTechTaskResponse>> listVisitResults(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam Long visitCaseId) {
        return Result.success(medicalTechApplicationService.listVisitResults(currentUser, visitCaseId));
    }

    @PostMapping("/tasks/{taskId}/sample-collect")
    public Result<MedicalTechTaskResponse> collectSample(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.collectSample(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/accept")
    public Result<MedicalTechTaskResponse> accept(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.accept(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/start")
    public Result<MedicalTechTaskResponse> start(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.start(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/complete")
    public Result<MedicalTechTaskResponse> complete(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @Valid @RequestBody CompleteTaskRequest request) {
        return Result.success(medicalTechApplicationService.complete(currentUser, taskId, request));
    }

    @PostMapping("/tasks/{taskId}/ai-preliminary-reports")
    public Result<AiPreliminaryReportResponse> createAiReport(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId,
            @Valid @RequestBody CreateAiPreliminaryReportRequest request) {
        return Result.success(medicalTechApplicationService.createAiReport(currentUser, taskId, request));
    }

    @GetMapping("/tasks/{taskId}/ai-preliminary-reports")
    public Result<List<AiPreliminaryReportResponse>> listAiReports(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.listAiReports(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/ai-preliminary-reports/generate")
    public Result<AiPreliminaryReportResponse> requestAiReport(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @RequestBody(required = false) RequestAiReportRequest request) {
        return Result.success(medicalTechApplicationService.requestAiReport(currentUser, taskId, request));
    }

    @PostMapping("/tasks/{taskId}/image-analysis")
    public Result<ImageAiAnalysisResponse> requestImageAnalysis(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @RequestBody(required = false) RequestAiReportRequest request) {
        return Result.success(medicalTechApplicationService.requestImageAnalysis(currentUser, taskId, request));
    }

    @GetMapping("/tasks/{taskId}/image-analysis")
    public Result<List<ImageAiAnalysisResponse>> listImageAnalyses(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(medicalTechApplicationService.listImageAnalyses(currentUser, taskId));
    }

    @PostMapping("/ai-preliminary-reports/{reportId}/review")
    public Result<AiPreliminaryReportResponse> reviewAiReport(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long reportId, @Valid @RequestBody ReviewAiReportRequest request) {
        return Result.success(medicalTechApplicationService.reviewAiReport(currentUser, reportId, request));
    }

    @PostMapping("/image-analysis/{analysisId}/review")
    public Result<ImageAiAnalysisResponse> reviewImageAnalysis(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long analysisId, @Valid @RequestBody ReviewAiAnalysisRequest request) {
        return Result.success(medicalTechApplicationService.reviewImageAnalysis(currentUser, analysisId, request));
    }

    @PostMapping("/tasks/{taskId}/final-result")
    public Result<FinalResultResponse> confirmFinalResult(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @Valid @RequestBody CreateFinalResultRequest request) {
        return Result.success(medicalTechApplicationService.confirmFinalResult(currentUser, taskId, request));
    }
}

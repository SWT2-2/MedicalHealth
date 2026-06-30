package com.neusoft.cloudclinic.treatment.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.treatment.application.TreatmentApplicationService;
import com.neusoft.cloudclinic.treatment.domain.TreatmentTaskType;
import com.neusoft.cloudclinic.treatment.dto.CompleteTaskRequest;
import com.neusoft.cloudclinic.treatment.dto.CorrectTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.CreateTreatmentExecutionRecordRequest;
import com.neusoft.cloudclinic.treatment.dto.ResolveManualReviewRequest;
import com.neusoft.cloudclinic.treatment.dto.TreatmentExecutionRecordResponse;
import com.neusoft.cloudclinic.treatment.dto.TreatmentManualReviewResponse;
import com.neusoft.cloudclinic.treatment.dto.TreatmentTaskResponse;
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
@RequestMapping("/api/treatment")
public class TreatmentController {

    private final TreatmentApplicationService treatmentApplicationService;

    public TreatmentController(TreatmentApplicationService treatmentApplicationService) {
        this.treatmentApplicationService = treatmentApplicationService;
    }

    @GetMapping("/tasks/{taskId}")
    public Result<TreatmentTaskResponse> getTask(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(treatmentApplicationService.getTask(currentUser, taskId));
    }

    @GetMapping("/tasks/mine")
    public Result<List<TreatmentTaskResponse>> listMine(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(treatmentApplicationService.listMine(currentUser));
    }

    @GetMapping("/tasks")
    public Result<List<TreatmentTaskResponse>> listByType(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam TreatmentTaskType taskType) {
        return Result.success(treatmentApplicationService.listByType(currentUser, taskType));
    }

    @GetMapping("/visit-results")
    public Result<List<TreatmentTaskResponse>> listVisitResults(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam Long visitCaseId) {
        return Result.success(treatmentApplicationService.listVisitResults(currentUser, visitCaseId));
    }

    @PostMapping("/tasks/{taskId}/accept")
    public Result<TreatmentTaskResponse> accept(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(treatmentApplicationService.accept(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/start")
    public Result<TreatmentTaskResponse> start(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(treatmentApplicationService.start(currentUser, taskId));
    }

    @PostMapping("/tasks/{taskId}/complete")
    public Result<TreatmentTaskResponse> complete(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @Valid @RequestBody CompleteTaskRequest request) {
        return Result.success(treatmentApplicationService.complete(currentUser, taskId, request));
    }

    @PostMapping("/tasks/{taskId}/execution-records")
    public Result<TreatmentExecutionRecordResponse> createExecutionRecord(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @Valid @RequestBody CreateTreatmentExecutionRecordRequest request) {
        return Result.success(treatmentApplicationService.createExecutionRecord(currentUser, taskId, request));
    }

    @GetMapping("/tasks/{taskId}/execution-records")
    public Result<List<TreatmentExecutionRecordResponse>> listExecutionRecords(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(treatmentApplicationService.listExecutionRecords(currentUser, taskId));
    }

    @PostMapping("/execution-records/{recordId}/correct")
    public Result<TreatmentExecutionRecordResponse> correctExecutionRecord(
            @CurrentUser CurrentUserInfo currentUser, @PathVariable Long recordId,
            @Valid @RequestBody CorrectTreatmentExecutionRecordRequest request) {
        return Result.success(treatmentApplicationService.correctExecutionRecord(currentUser, recordId, request));
    }

    @PostMapping("/tasks/{taskId}/manual-reviews/resolve")
    public Result<TreatmentManualReviewResponse> resolveManualReview(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId, @Valid @RequestBody ResolveManualReviewRequest request) {
        return Result.success(treatmentApplicationService.resolveManualReview(currentUser, taskId, request));
    }

    @GetMapping("/tasks/{taskId}/manual-reviews")
    public Result<List<TreatmentManualReviewResponse>> listManualReviews(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long taskId) {
        return Result.success(treatmentApplicationService.listManualReviews(currentUser, taskId));
    }
}

package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.ScheduleSuggestionApplicationService;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionApplyRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionConflictResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionCreateRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionItemPatchRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionResponse;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog/schedule-suggestions")
public class ScheduleSuggestionController {

    private final ScheduleSuggestionApplicationService applicationService;

    public ScheduleSuggestionController(ScheduleSuggestionApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @PostMapping
    public Result<ScheduleSuggestionResponse> create(@RequestBody @Valid ScheduleSuggestionCreateRequest request,
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(applicationService.createScheduleSuggestion(request, currentUser, idempotencyKey));
    }

    @GetMapping
    public Result<List<ScheduleSuggestionResponse>> list(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long departmentId) {
        return Result.success(applicationService.list(currentUser, departmentId));
    }

    @GetMapping("/{draftId}")
    public Result<ScheduleSuggestionResponse> get(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long draftId) {
        return Result.success(applicationService.get(currentUser, draftId));
    }

    @PatchMapping("/{draftId}/items/{itemId}")
    public Result<ScheduleSuggestionResponse> updateItem(@PathVariable Long draftId, @PathVariable Long itemId,
            @RequestBody @Valid ScheduleSuggestionItemPatchRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(applicationService.updateItem(draftId, itemId, request, currentUser));
    }

    @PostMapping("/{draftId}/conflicts/check")
    public Result<ScheduleSuggestionConflictResponse> checkConflicts(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long draftId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(applicationService.checkConflicts(currentUser, draftId, idempotencyKey));
    }

    @PostMapping("/{draftId}/apply")
    public Result<ScheduleSuggestionResponse> apply(@PathVariable Long draftId,
            @RequestBody(required = false) ScheduleSuggestionApplyRequest request,
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(applicationService.apply(draftId, request, currentUser, idempotencyKey));
    }
}

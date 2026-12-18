package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.StaffApplicationService;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.DisableStaffRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffRequest;
import com.neusoft.cloudclinic.catalog.dto.StaffResponse;
import com.neusoft.cloudclinic.common.api.PageRequest;
import com.neusoft.cloudclinic.common.api.PageResult;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog/staff")
public class StaffController {

    private final StaffApplicationService applicationService;

    public StaffController(StaffApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @GetMapping
    public Result<PageResult<StaffResponse>> list(@RequestParam(required = false) StaffRole role,
            @RequestParam(required = false) StaffStatus status,
            @RequestParam(required = false) Long departmentId,
            PageRequest pageRequest) {
        return Result.success(applicationService.listStaff(role, status, departmentId, pageRequest));
    }

    @GetMapping("/{id}")
    public Result<StaffResponse> detail(@PathVariable Long id) {
        return Result.success(applicationService.getStaff(id));
    }

    @PostMapping
    public Result<StaffResponse> create(@RequestBody @Valid StaffRequest request,
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
        return Result.success(applicationService.createStaff(request, currentUser, traceId));
    }

    @PutMapping("/{id}")
    public Result<StaffResponse> update(@PathVariable Long id,
            @RequestBody @Valid StaffRequest request,
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
        return Result.success(applicationService.updateStaff(id, request, currentUser, traceId));
    }

    @PostMapping("/{id}/disable")
    public Result<StaffResponse> disable(@PathVariable Long id,
            @RequestBody @Valid DisableStaffRequest request,
            @CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
        return Result.success(applicationService.disableStaff(id, request.getReason(), currentUser, traceId));
    }
}

package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.ScheduleApplicationService;
import com.neusoft.cloudclinic.catalog.dto.ScheduleRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSnapshotResponse;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/catalog/schedules")
public class ScheduleController {

    private final ScheduleApplicationService applicationService;

    public ScheduleController(ScheduleApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @GetMapping("/available")
    public Result<List<ScheduleSnapshotResponse>> available(@RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long doctorProfileId,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate) {
        return Result.success(applicationService.findAvailableSchedules(departmentId, doctorProfileId, startDate, endDate));
    }

    @PostMapping
    public Result<ScheduleSnapshotResponse> create(@RequestBody @Valid ScheduleRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(applicationService.createSchedule(request, currentUser));
    }

    @PutMapping("/{id}")
    public Result<ScheduleSnapshotResponse> update(@PathVariable Long id,
            @RequestBody @Valid ScheduleRequest request,
            @CurrentUser CurrentUserInfo currentUser) {
        return Result.success(applicationService.updateSchedule(id, request, currentUser));
    }
}

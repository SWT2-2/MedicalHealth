package com.neusoft.cloudclinic.catalog.controller;

import com.neusoft.cloudclinic.catalog.application.ScheduleApplicationService;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewRequest;
import com.neusoft.cloudclinic.catalog.dto.ReservePreviewResponse;
import com.neusoft.cloudclinic.catalog.dto.ReleaseScheduleResponse;
import com.neusoft.cloudclinic.catalog.dto.ReserveScheduleResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSnapshotResponse;
import com.neusoft.cloudclinic.catalog.security.ServiceTokenGuard;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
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
@RequestMapping("/api/internal/catalog/schedules")
public class InternalScheduleController {

    private final ScheduleApplicationService applicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalScheduleController(ScheduleApplicationService applicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.applicationService = applicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/available")
    public Result<List<ScheduleSnapshotResponse>> available(
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long doctorProfileId,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.read", traceId);
        return Result.success(applicationService.findAvailableSchedules(departmentId, doctorProfileId,
                startDate, endDate));
    }

    @PostMapping("/{id}/reserve-preview")
    public Result<ReservePreviewResponse> reservePreview(@PathVariable Long id,
            @RequestBody @Valid ReservePreviewRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        serviceTokenGuard.requireScope(authorization, "catalog.schedule.reserve-preview", traceId);
        return Result.success(applicationService.reservePreview(id, request));
    }

    @PostMapping("/{id}/reserve")
    public Result<ReserveScheduleResponse> reserve(@PathVariable Long id,
            @RequestBody @Valid ReservePreviewRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        serviceTokenGuard.requireScope(authorization, "catalog.schedule.reserve", traceId);
        return Result.success(applicationService.reserve(id, request, idempotencyKey));
    }

    @PostMapping("/{id}/release")
    public Result<ReleaseScheduleResponse> release(@PathVariable Long id,
            @RequestBody @Valid ReservePreviewRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        serviceTokenGuard.requireScope(authorization, "catalog.schedule.release", traceId);
        return Result.success(applicationService.release(id, request, idempotencyKey));
    }
}

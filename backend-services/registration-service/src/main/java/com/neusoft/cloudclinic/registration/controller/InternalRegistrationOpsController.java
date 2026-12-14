package com.neusoft.cloudclinic.registration.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.application.EventOpsApplicationService;
import com.neusoft.cloudclinic.common.dto.OpsEventCommandRequest;
import com.neusoft.cloudclinic.common.dto.OpsEventCommandResponse;
import com.neusoft.cloudclinic.common.dto.OpsEventRecordResponse;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.registration.security.ServiceTokenGuard;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/registration/ops")
public class InternalRegistrationOpsController {

    private final EventOpsApplicationService eventOpsApplicationService;
    private final ServiceTokenGuard serviceTokenGuard;

    public InternalRegistrationOpsController(EventOpsApplicationService eventOpsApplicationService,
            ServiceTokenGuard serviceTokenGuard) {
        this.eventOpsApplicationService = eventOpsApplicationService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @GetMapping("/{stream}")
    public Result<List<OpsEventRecordResponse>> list(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable String stream) {
        serviceTokenGuard.requireScope(authorization, readScope(stream), traceId);
        return Result.success(eventOpsApplicationService.list(stream));
    }

    @PostMapping("/{stream}/{eventId}/replay")
    public Result<OpsEventCommandResponse> replay(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable String stream, @PathVariable Long eventId,
            @RequestBody OpsEventCommandRequest request) {
        serviceTokenGuard.requireScope(authorization, "ops.event.replay", traceId);
        return Result.success(eventOpsApplicationService.replay(stream, eventId, request));
    }

    @PostMapping("/{stream}/{eventId}/skip")
    public Result<OpsEventCommandResponse> skip(@RequestHeader("Authorization") String authorization,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId,
            @PathVariable String stream, @PathVariable Long eventId,
            @RequestBody OpsEventCommandRequest request) {
        serviceTokenGuard.requireScope(authorization, "ops.event.skip", traceId);
        return Result.success(eventOpsApplicationService.skip(stream, eventId, request));
    }

    private String readScope(String stream) {
        return switch (stream) {
            case "outbox" -> "ops.outbox.read";
            case "inbox" -> "ops.inbox.read";
            case "dead-letters" -> "ops.dead-letter.read";
            default -> "ops.unsupported.read";
        };
    }
}

package com.neusoft.cloudclinic.registration.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.application.RegistrationApplicationService;
import com.neusoft.cloudclinic.registration.dto.QueueTicketResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/registrations/queue")
public class QueueController {

    private final RegistrationApplicationService registrationApplicationService;

    public QueueController(RegistrationApplicationService registrationApplicationService) {
        this.registrationApplicationService = registrationApplicationService;
    }

    @GetMapping
    public Result<List<QueueTicketResponse>> list(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long doctorProfileId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate appointmentDate) {
        return Result.success(registrationApplicationService.listQueue(currentUser, doctorProfileId, appointmentDate));
    }

    @PostMapping("/call-next")
    public Result<QueueTicketResponse> callNext(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long doctorProfileId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate appointmentDate) {
        return Result.success(registrationApplicationService.callNext(currentUser, doctorProfileId, appointmentDate,
                idempotencyKey));
    }

    @PostMapping("/{ticketId}/call")
    public Result<QueueTicketResponse> call(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long ticketId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(registrationApplicationService.call(currentUser, ticketId, idempotencyKey));
    }

    @PostMapping("/{ticketId}/skip")
    public Result<QueueTicketResponse> skip(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long ticketId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(registrationApplicationService.skip(currentUser, ticketId, idempotencyKey));
    }

    @PostMapping("/{ticketId}/recall")
    public Result<QueueTicketResponse> recall(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long ticketId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(registrationApplicationService.recall(currentUser, ticketId, idempotencyKey));
    }

    @PostMapping("/{ticketId}/accept")
    public Result<QueueTicketResponse> accept(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long ticketId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(registrationApplicationService.accept(currentUser, ticketId, idempotencyKey));
    }

    @PostMapping("/{ticketId}/complete")
    public Result<QueueTicketResponse> complete(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long ticketId, @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(registrationApplicationService.complete(currentUser, ticketId, idempotencyKey));
    }
}

package com.neusoft.cloudclinic.kingbase.controller;

import com.neusoft.cloudclinic.kingbase.dto.CreateVisitRecordRequest;
import com.neusoft.cloudclinic.kingbase.dto.UpdateRegistrationStatusRequest;
import com.neusoft.cloudclinic.kingbase.dto.VisitRecordResponse;
import com.neusoft.cloudclinic.kingbase.service.KingbaseVisitRecordService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/kingbase/visit-records")
public class KingbaseVisitRecordController {
    private final KingbaseVisitRecordService service;

    public KingbaseVisitRecordController(KingbaseVisitRecordService service) {
        this.service = service;
    }

    @GetMapping
    public List<VisitRecordResponse> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        return service.search(keyword, status);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VisitRecordResponse create(@Valid @RequestBody CreateVisitRecordRequest request) {
        return service.create(request);
    }

    @PatchMapping("/{registrationId}/status")
    public VisitRecordResponse updateStatus(
            @PathVariable Long registrationId,
            @Valid @RequestBody UpdateRegistrationStatusRequest request) {
        return service.updateStatus(registrationId, request);
    }

    @DeleteMapping("/{registrationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long registrationId) {
        service.delete(registrationId);
    }
}


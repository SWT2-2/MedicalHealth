package com.neusoft.cloudclinic.pharmacy.controller;

import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.pharmacy.application.PharmacyApplicationService;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompletePharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseOrderResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryRequest;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyReturnResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PrepareDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.RequestPharmacyReturnRequest;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.util.List;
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
@RequestMapping("/api/pharmacy")
public class PharmacyController {

    private final PharmacyApplicationService pharmacyApplicationService;

    public PharmacyController(PharmacyApplicationService pharmacyApplicationService) {
        this.pharmacyApplicationService = pharmacyApplicationService;
    }

    @GetMapping({"/dispense-orders", "/queue"})
    public Result<List<DispenseOrderResponse>> queue(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) DispenseStatus status) {
        return Result.success(pharmacyApplicationService.queue(currentUser, status));
    }

    @GetMapping("/dispense-orders/{orderId:\\d+}")
    public Result<DispenseOrderResponse> getOrder(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long orderId) {
        return Result.success(pharmacyApplicationService.getOrder(currentUser, orderId));
    }

    @GetMapping("/dispense-orders/mine")
    public Result<List<DispenseOrderResponse>> listMine(@CurrentUser CurrentUserInfo currentUser) {
        return Result.success(pharmacyApplicationService.listMine(currentUser));
    }

    @GetMapping("/inventory")
    public Result<List<PharmacyInventoryResponse>> inventory(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) String status) {
        return Result.success(pharmacyApplicationService.inventory(currentUser, status));
    }

    @PostMapping("/inventory")
    public Result<PharmacyInventoryResponse> createInventory(@CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody PharmacyInventoryRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.createInventory(currentUser, request, idempotencyKey));
    }

    @PutMapping("/inventory/{inventoryId}")
    public Result<PharmacyInventoryResponse> updateInventory(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long inventoryId,
            @Valid @RequestBody PharmacyInventoryRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.updateInventory(currentUser, inventoryId, request, idempotencyKey));
    }

    @PostMapping("/inventory/{inventoryId}/disable")
    public Result<PharmacyInventoryResponse> disableInventory(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long inventoryId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.disableInventory(currentUser, inventoryId, idempotencyKey));
    }

    @PostMapping("/dispense-orders/{orderId:\\d+}/prepare")
    public Result<DispenseOrderResponse> prepare(@PathVariable Long orderId,
            @CurrentUser CurrentUserInfo currentUser, @Valid @RequestBody(required = false) PrepareDispenseRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.prepare(orderId, currentUser, request, idempotencyKey));
    }

    @PostMapping("/dispense-orders/{orderId:\\d+}/dispense")
    public Result<DispenseOrderResponse> complete(@PathVariable Long orderId,
            @CurrentUser CurrentUserInfo currentUser, @Valid @RequestBody(required = false) CompleteDispenseRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.complete(orderId, currentUser, request, idempotencyKey));
    }

    @PostMapping("/dispense-orders/{orderId:\\d+}/returns")
    public Result<PharmacyReturnResponse> requestReturn(@PathVariable Long orderId,
            @CurrentUser CurrentUserInfo currentUser, @Valid @RequestBody RequestPharmacyReturnRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.requestReturn(orderId, currentUser, request, idempotencyKey));
    }

    @GetMapping("/dispense-orders/{orderId:\\d+}/returns")
    public Result<List<PharmacyReturnResponse>> listReturns(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long orderId) {
        return Result.success(pharmacyApplicationService.listReturns(currentUser, orderId));
    }

    @Hidden
    @PostMapping("/returns/{returnId}/complete")
    public Result<PharmacyReturnResponse> completeReturn(@PathVariable Long returnId,
            @CurrentUser CurrentUserInfo currentUser,
            @Valid @RequestBody(required = false) CompletePharmacyReturnRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.success(pharmacyApplicationService.completeReturn(returnId, currentUser, request, idempotencyKey));
    }
}

package com.neusoft.cloudclinic.billing.controller;

import com.neusoft.cloudclinic.billing.application.BillingApplicationService;
import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.SettlementStatus;
import com.neusoft.cloudclinic.billing.dto.ApplyRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ApproveRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ChargeBillResponse;
import com.neusoft.cloudclinic.billing.dto.CloseRefundRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementAdjustmentRequest;
import com.neusoft.cloudclinic.billing.dto.ConfirmSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.CreateSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.ExportSettlementRequest;
import com.neusoft.cloudclinic.billing.dto.InvoiceResponse;
import com.neusoft.cloudclinic.billing.dto.IssueInvoiceRequest;
import com.neusoft.cloudclinic.billing.dto.PayChargeBillRequest;
import com.neusoft.cloudclinic.billing.dto.PaymentResponse;
import com.neusoft.cloudclinic.billing.dto.RefundResponse;
import com.neusoft.cloudclinic.billing.dto.RejectRefundRequest;
import com.neusoft.cloudclinic.billing.dto.SettlementResponse;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/billing")
public class BillingController {

    private final BillingApplicationService billingApplicationService;

    public BillingController(BillingApplicationService billingApplicationService) {
        this.billingApplicationService = billingApplicationService;
    }

    @GetMapping("/charge-bills")
    public Result<List<ChargeBillResponse>> list(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) ChargeBillStatus status,
            @RequestParam(required = false) BillingBusinessType businessType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        if (!isBillingOperator(currentUser)
                || (patientId == null && status == null && businessType == null && dateFrom == null && dateTo == null)) {
            return Result.success(billingApplicationService.listForCurrentPatient(currentUser));
        }
        return Result.success(billingApplicationService.listForCurrentPatient(currentUser, patientId, status,
                businessType, dateFrom, dateTo));
    }

    private boolean isBillingOperator(CurrentUserInfo currentUser) {
        return currentUser != null && currentUser.getAccountId() != null
                && ("CASHIER".equals(currentUser.getActiveRole()) || "ADMIN".equals(currentUser.getActiveRole()));
    }

    @GetMapping("/charge-bills/{chargeBillId}")
    public Result<ChargeBillResponse> get(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long chargeBillId) {
        return Result.success(billingApplicationService.getForCurrentPatient(currentUser, chargeBillId));
    }

    @PostMapping("/charge-bills/{chargeBillId}/pay")
    public Result<PaymentResponse> pay(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long chargeBillId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PayChargeBillRequest request) {
        return Result.success(billingApplicationService.payForCurrentPatient(currentUser, chargeBillId, request,
                idempotencyKey));
    }

    @PostMapping("/charge-bills/{chargeBillId}/refunds")
    public Result<RefundResponse> applyRefund(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long chargeBillId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ApplyRefundRequest request) {
        return Result.success(billingApplicationService.applyRefundForCurrentPatient(currentUser, chargeBillId,
                request, idempotencyKey));
    }

    @GetMapping("/charge-bills/{chargeBillId}/refunds")
    public Result<List<RefundResponse>> listRefunds(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long chargeBillId) {
        return Result.success(billingApplicationService.listRefundsForCurrentPatient(currentUser, chargeBillId));
    }

    @PostMapping("/refunds/{refundId}/approve")
    public Result<RefundResponse> approveRefund(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long refundId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody(required = false) ApproveRefundRequest request) {
        return Result.success(billingApplicationService.approveRefundForOperator(currentUser, refundId, request,
                idempotencyKey));
    }

    @PostMapping("/refunds/{refundId}/reject")
    public Result<RefundResponse> rejectRefund(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long refundId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody RejectRefundRequest request) {
        return Result.success(billingApplicationService.rejectRefundForOperator(currentUser, refundId, request,
                idempotencyKey));
    }

    @PostMapping("/refunds/{refundId}/manual-close")
    public Result<RefundResponse> closeRefund(@CurrentUser CurrentUserInfo currentUser, @PathVariable Long refundId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CloseRefundRequest request) {
        return Result.success(billingApplicationService.closeFailedRefundForOperator(currentUser, refundId, request,
                idempotencyKey));
    }

    @PostMapping("/charge-bills/{chargeBillId}/invoices")
    public Result<InvoiceResponse> issueInvoice(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long chargeBillId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody(required = false) IssueInvoiceRequest request) {
        return Result.success(billingApplicationService.issueInvoiceForOperator(currentUser, chargeBillId, request,
                idempotencyKey));
    }

    @GetMapping("/charge-bills/{chargeBillId}/invoices")
    public Result<List<InvoiceResponse>> listInvoices(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long chargeBillId) {
        return Result.success(billingApplicationService.listInvoicesForCurrentPatient(currentUser, chargeBillId));
    }

    @PostMapping("/invoices/{invoiceId}/reprint")
    public Result<InvoiceResponse> reprintInvoice(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long invoiceId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return Result.success(billingApplicationService.reprintInvoiceForOperator(currentUser, invoiceId,
                idempotencyKey));
    }

    @PostMapping("/settlements")
    public Result<SettlementResponse> createSettlement(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateSettlementRequest request) {
        return Result.success(billingApplicationService.createSettlementForOperator(currentUser, request,
                idempotencyKey));
    }

    @GetMapping("/settlements/{settlementId}")
    public Result<SettlementResponse> getSettlement(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long settlementId) {
        return Result.success(billingApplicationService.getSettlementForOperator(currentUser, settlementId));
    }

    @GetMapping("/settlements")
    public Result<List<SettlementResponse>> listSettlements(@CurrentUser CurrentUserInfo currentUser,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) SettlementStatus status) {
        return Result.success(billingApplicationService.listSettlementsForOperator(currentUser, dateFrom, dateTo,
                status));
    }

    @PostMapping("/settlements/{settlementId}/confirm")
    public Result<SettlementResponse> confirmSettlement(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long settlementId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody(required = false) ConfirmSettlementRequest request) {
        return Result.success(billingApplicationService.confirmSettlementForOperator(currentUser, settlementId,
                request, idempotencyKey));
    }

    @PostMapping("/settlements/{settlementId}/adjustments/confirm")
    public Result<SettlementResponse> confirmSettlementAdjustment(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long settlementId,
            @Valid @RequestBody ConfirmSettlementAdjustmentRequest request) {
        return Result.success(billingApplicationService.confirmSettlementAdjustmentForOperator(currentUser,
                settlementId, request));
    }

    @PostMapping("/settlements/{settlementId}/export")
    public Result<SettlementResponse> exportSettlement(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long settlementId,
            @Valid @RequestBody(required = false) ExportSettlementRequest request) {
        return Result.success(billingApplicationService.exportSettlementForOperator(currentUser, settlementId,
                request));
    }
}

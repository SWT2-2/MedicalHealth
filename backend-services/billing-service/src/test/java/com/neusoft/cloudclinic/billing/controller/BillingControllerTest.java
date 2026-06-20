package com.neusoft.cloudclinic.billing.controller;

import com.neusoft.cloudclinic.billing.application.BillingApplicationService;
import com.neusoft.cloudclinic.billing.domain.BillingBusinessType;
import com.neusoft.cloudclinic.billing.domain.ChargeBillStatus;
import com.neusoft.cloudclinic.billing.domain.InvoiceStatus;
import com.neusoft.cloudclinic.billing.domain.RefundStatus;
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
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BillingController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        BillingController.class,
        BillingControllerTest.CurrentUserResolverConfig.class
})
class BillingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private BillingApplicationService billingApplicationService;

    @Test
    void listBindsCurrentUserAndDoesNotRequirePatientIdQuery() throws Exception {
        when(billingApplicationService.listForCurrentPatient(CurrentUserResolverConfig.TEST_USER))
                .thenReturn(List.of(chargeBill()));

        mockMvc.perform(get("/api/billing/charge-bills")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(99));

        verify(billingApplicationService).listForCurrentPatient(CurrentUserResolverConfig.TEST_USER);
    }

    @Test
    void listIgnoresClientPatientIdQueryForServiceMethodSelection() throws Exception {
        when(billingApplicationService.listForCurrentPatient(CurrentUserResolverConfig.TEST_USER))
                .thenReturn(List.of(chargeBill()));

        mockMvc.perform(get("/api/billing/charge-bills?patientId=999")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN))
                .andExpect(status().isOk());

        verify(billingApplicationService).listForCurrentPatient(CurrentUserResolverConfig.TEST_USER);
        verify(billingApplicationService, never()).listByPatient(999L);
    }

    @Test
    void listSupportsCashierWorkbenchTokenOnSameEndpoint() throws Exception {
        when(billingApplicationService.listForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER))
                .thenReturn(List.of(chargeBill()));

        mockMvc.perform(get("/api/billing/charge-bills")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(99));

        verify(billingApplicationService).listForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER);
    }

    @Test
    void getBindsCurrentUserAndBillId() throws Exception {
        when(billingApplicationService.getForCurrentPatient(CurrentUserResolverConfig.TEST_USER, 99L))
                .thenReturn(chargeBill());

        mockMvc.perform(get("/api/billing/charge-bills/99")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(99));

        verify(billingApplicationService).getForCurrentPatient(CurrentUserResolverConfig.TEST_USER, 99L);
    }

    @Test
    void getSupportsCashierWorkbenchTokenOnSameEndpoint() throws Exception {
        when(billingApplicationService.getForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER, 99L))
                .thenReturn(chargeBill());

        mockMvc.perform(get("/api/billing/charge-bills/99")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(99));

        verify(billingApplicationService).getForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER, 99L);
    }

    @Test
    void payBindsCurrentUserBillIdAndBody() throws Exception {
        when(billingApplicationService.payForCurrentPatient(eq(CurrentUserResolverConfig.TEST_USER), eq(99L), any(),
                eq("idem-pay")))
                .thenReturn(new PaymentResponse(100L, "PAY100", 99L, new BigDecimal("20.00"),
                        "SUCCEEDED", LocalDateTime.now()));

        mockMvc.perform(post("/api/billing/charge-bills/99/pay")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN)
                        .header("Idempotency-Key", "idem-pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"MOCK_PAY\",\"operatorSource\":\"patient\",\"traceId\":\"trace\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentRecordId").value(100));

        verify(billingApplicationService).payForCurrentPatient(eq(CurrentUserResolverConfig.TEST_USER), eq(99L),
                org.mockito.ArgumentMatchers.argThat((PayChargeBillRequest request) ->
                        "MOCK_PAY".equals(request.paymentMethod())
                                && "patient".equals(request.operatorSource())
                                && "trace".equals(request.traceId())),
                eq("idem-pay"));
    }

    @Test
    void paySupportsCashierWorkbenchTokenOnSameEndpoint() throws Exception {
        when(billingApplicationService.payForCurrentPatient(eq(CurrentUserResolverConfig.CASHIER_USER), eq(99L), any(),
                eq("idem-pay")))
                .thenReturn(new PaymentResponse(100L, "PAY100", 99L, new BigDecimal("20.00"),
                        "SUCCEEDED", LocalDateTime.now()));

        mockMvc.perform(post("/api/billing/charge-bills/99/pay")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .header("Idempotency-Key", "idem-pay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"MOCK_PAY\",\"operatorSource\":\"cashier\",\"traceId\":\"trace\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentRecordId").value(100));

        verify(billingApplicationService).payForCurrentPatient(eq(CurrentUserResolverConfig.CASHIER_USER), eq(99L),
                org.mockito.ArgumentMatchers.argThat((PayChargeBillRequest request) ->
                        "MOCK_PAY".equals(request.paymentMethod())
                                && "cashier".equals(request.operatorSource())),
                eq("idem-pay"));
    }

    @Test
    void applyRefundBindsCurrentUserBillIdAndBody() throws Exception {
        when(billingApplicationService.applyRefundForCurrentPatient(eq(CurrentUserResolverConfig.TEST_USER), eq(99L),
                any())).thenReturn(refund());

        mockMvc.perform(post("/api/billing/charge-bills/99/refunds")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5.00,\"reason\":\"退费\",\"operatorId\":\"patient\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(201));

        verify(billingApplicationService).applyRefundForCurrentPatient(eq(CurrentUserResolverConfig.TEST_USER),
                eq(99L), argThat((ApplyRefundRequest request) ->
                        request.amount().compareTo(new BigDecimal("5.00")) == 0
                                && "退费".equals(request.reason())
                                && "patient".equals(request.operatorId())));
        verify(billingApplicationService, never()).applyRefund(eq(99L), any());
    }

    @Test
    void applyRefundSupportsCashierWorkbenchTokenOnSameEndpoint() throws Exception {
        when(billingApplicationService.applyRefundForCurrentPatient(eq(CurrentUserResolverConfig.CASHIER_USER), eq(99L),
                any())).thenReturn(refund());

        mockMvc.perform(post("/api/billing/charge-bills/99/refunds")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5.00,\"reason\":\"退费\",\"operatorId\":\"cashier\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(201));

        verify(billingApplicationService).applyRefundForCurrentPatient(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(99L), argThat((ApplyRefundRequest request) ->
                        request.amount().compareTo(new BigDecimal("5.00")) == 0
                                && "cashier".equals(request.operatorId())));
    }

    @Test
    void listRefundsBindsCurrentUserAndBillId() throws Exception {
        when(billingApplicationService.listRefundsForCurrentPatient(CurrentUserResolverConfig.TEST_USER, 99L))
                .thenReturn(List.of(refund()));

        mockMvc.perform(get("/api/billing/charge-bills/99/refunds")
                        .header("Authorization", CurrentUserResolverConfig.USER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(201));

        verify(billingApplicationService).listRefundsForCurrentPatient(CurrentUserResolverConfig.TEST_USER, 99L);
        verify(billingApplicationService, never()).listRefunds(99L);
    }

    @Test
    void listRefundsSupportsCashierWorkbenchTokenOnSameEndpoint() throws Exception {
        when(billingApplicationService.listRefundsForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER, 99L))
                .thenReturn(List.of(refund()));

        mockMvc.perform(get("/api/billing/charge-bills/99/refunds")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(201));

        verify(billingApplicationService).listRefundsForCurrentPatient(CurrentUserResolverConfig.CASHIER_USER, 99L);
    }

    @Test
    void approveRefundBindsCurrentOperatorRefundIdAndBody() throws Exception {
        when(billingApplicationService.approveRefundForOperator(eq(CurrentUserResolverConfig.CASHIER_USER), eq(201L),
                any())).thenReturn(refundWithStatus(201L, RefundStatus.SUCCEEDED));

        mockMvc.perform(post("/api/billing/refunds/201/approve")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorId\":\"client\",\"note\":\"同意\",\"simulateFailure\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(201));

        verify(billingApplicationService).approveRefundForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(201L), argThat((ApproveRefundRequest request) ->
                        "client".equals(request.operatorId())
                                && "同意".equals(request.note())
                                && Boolean.FALSE.equals(request.simulateFailure())));
        verify(billingApplicationService, never()).approveRefund(eq(201L), any());
    }

    @Test
    void rejectRefundBindsCurrentOperatorRefundIdAndBody() throws Exception {
        when(billingApplicationService.rejectRefundForOperator(eq(CurrentUserResolverConfig.CASHIER_USER), eq(202L),
                any())).thenReturn(refundWithStatus(202L, RefundStatus.REJECTED));

        mockMvc.perform(post("/api/billing/refunds/202/reject")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectReason\":\"资料不符\",\"operatorId\":\"client\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(202));

        verify(billingApplicationService).rejectRefundForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(202L), argThat((RejectRefundRequest request) ->
                        "资料不符".equals(request.rejectReason())
                                && "client".equals(request.operatorId())));
        verify(billingApplicationService, never()).rejectRefund(eq(202L), any());
    }

    @Test
    void closeRefundBindsCurrentOperatorRefundIdAndBody() throws Exception {
        when(billingApplicationService.closeFailedRefundForOperator(eq(CurrentUserResolverConfig.ADMIN_USER), eq(203L),
                any())).thenReturn(refundWithStatus(203L, RefundStatus.MANUAL_CLOSED));

        mockMvc.perform(post("/api/billing/refunds/203/manual-close")
                        .header("Authorization", CurrentUserResolverConfig.ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"线下处理\",\"operatorId\":\"client\",\"allowArchive\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(203));

        verify(billingApplicationService).closeFailedRefundForOperator(eq(CurrentUserResolverConfig.ADMIN_USER),
                eq(203L), argThat((CloseRefundRequest request) ->
                        "线下处理".equals(request.reason())
                                && "client".equals(request.operatorId())
                                && Boolean.TRUE.equals(request.allowArchive())));
        verify(billingApplicationService, never()).closeFailedRefund(eq(203L), any());
    }

    @Test
    void issueInvoiceBindsCurrentOperatorBillIdAndBody() throws Exception {
        when(billingApplicationService.issueInvoiceForOperator(eq(CurrentUserResolverConfig.CASHIER_USER), eq(99L),
                any())).thenReturn(invoice(301L, 99L));

        mockMvc.perform(post("/api/billing/charge-bills/99/invoices")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorId\":\"client\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(301));

        verify(billingApplicationService).issueInvoiceForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(99L), argThat((IssueInvoiceRequest request) ->
                        request != null && "client".equals(request.operatorId())));
        verify(billingApplicationService, never()).issueInvoice(eq(99L), any());
    }

    @Test
    void listInvoicesBindsCurrentOperatorAndBillId() throws Exception {
        when(billingApplicationService.listInvoicesForOperator(CurrentUserResolverConfig.CASHIER_USER, 99L))
                .thenReturn(List.of(invoice(301L, 99L)));

        mockMvc.perform(get("/api/billing/charge-bills/99/invoices")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(301));

        verify(billingApplicationService).listInvoicesForOperator(CurrentUserResolverConfig.CASHIER_USER, 99L);
        verify(billingApplicationService, never()).listInvoices(99L);
    }

    @Test
    void reprintInvoiceBindsCurrentOperatorAndInvoiceId() throws Exception {
        when(billingApplicationService.reprintInvoiceForOperator(CurrentUserResolverConfig.CASHIER_USER, 301L))
                .thenReturn(invoice(301L, 99L));

        mockMvc.perform(post("/api/billing/invoices/301/reprint")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(301));

        verify(billingApplicationService).reprintInvoiceForOperator(CurrentUserResolverConfig.CASHIER_USER, 301L);
        verify(billingApplicationService, never()).reprintInvoice(301L);
    }

    @Test
    void adminCanAccessInvoiceEndpoint() throws Exception {
        when(billingApplicationService.listInvoicesForOperator(CurrentUserResolverConfig.ADMIN_USER, 99L))
                .thenReturn(List.of(invoice(301L, 99L)));

        mockMvc.perform(get("/api/billing/charge-bills/99/invoices")
                        .header("Authorization", CurrentUserResolverConfig.ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(301));

        verify(billingApplicationService).listInvoicesForOperator(CurrentUserResolverConfig.ADMIN_USER, 99L);
    }

    @Test
    void createSettlementBindsCurrentOperatorAndBody() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.createSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER), any()))
                .thenReturn(settlement(401L, date, SettlementStatus.GENERATED, null));

        mockMvc.perform(post("/api/billing/settlements")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"settlementDate\":\"2026-06-17\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(billingApplicationService).createSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                argThat((CreateSettlementRequest request) -> date.equals(request.settlementDate())));
        verify(billingApplicationService, never()).createSettlement(any());
    }

    @Test
    void getSettlementBindsCurrentOperatorAndSettlementId() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.getSettlementForOperator(CurrentUserResolverConfig.CASHIER_USER, 401L))
                .thenReturn(settlement(401L, date, SettlementStatus.GENERATED, null));

        mockMvc.perform(get("/api/billing/settlements/401")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(billingApplicationService).getSettlementForOperator(CurrentUserResolverConfig.CASHIER_USER, 401L);
        verify(billingApplicationService, never()).getSettlement(401L);
    }

    @Test
    void listSettlementsBindsCurrentOperatorAndQueryParams() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.listSettlementsForOperator(CurrentUserResolverConfig.CASHIER_USER,
                date, date, SettlementStatus.CONFIRMED))
                .thenReturn(List.of(settlement(401L, date, SettlementStatus.CONFIRMED, "1001")));

        mockMvc.perform(get("/api/billing/settlements")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .param("dateFrom", "2026-06-17")
                        .param("dateTo", "2026-06-17")
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(401))
                .andExpect(jsonPath("$.data[0].status").value("CONFIRMED"));

        verify(billingApplicationService).listSettlementsForOperator(CurrentUserResolverConfig.CASHIER_USER,
                date, date, SettlementStatus.CONFIRMED);
    }

    @Test
    void confirmSettlementBindsCurrentOperatorSettlementIdAndBody() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.confirmSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(401L), any())).thenReturn(settlement(401L, date, SettlementStatus.CONFIRMED, "1001"));

        mockMvc.perform(post("/api/billing/settlements/401/confirm")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorId\":\"client\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401))
                .andExpect(jsonPath("$.data.confirmedBy").value("1001"));

        verify(billingApplicationService).confirmSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(401L), argThat((ConfirmSettlementRequest request) ->
                        request != null && "client".equals(request.operatorId())));
        verify(billingApplicationService, never()).confirmSettlement(eq(401L), any());
    }

    @Test
    void adminCanAccessSettlementEndpoint() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.getSettlementForOperator(CurrentUserResolverConfig.ADMIN_USER, 401L))
                .thenReturn(settlement(401L, date, SettlementStatus.GENERATED, null));

        mockMvc.perform(get("/api/billing/settlements/401")
                        .header("Authorization", CurrentUserResolverConfig.ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(billingApplicationService).getSettlementForOperator(CurrentUserResolverConfig.ADMIN_USER, 401L);
    }

    @Test
    void confirmSettlementAdjustmentBindsCurrentOperatorSettlementIdAndBody() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.confirmSettlementAdjustmentForOperator(
                eq(CurrentUserResolverConfig.ADMIN_USER), eq(401L), any()))
                .thenReturn(settlement(401L, date, SettlementStatus.GENERATED, null));

        mockMvc.perform(post("/api/billing/settlements/401/adjustments/confirm")
                        .header("Authorization", CurrentUserResolverConfig.ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adjustmentAmount\":1.25,\"reason\":\"cash diff\",\"operatorId\":\"client\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(billingApplicationService).confirmSettlementAdjustmentForOperator(
                eq(CurrentUserResolverConfig.ADMIN_USER), eq(401L),
                argThat((ConfirmSettlementAdjustmentRequest request) ->
                        request.adjustmentAmount().compareTo(new BigDecimal("1.25")) == 0
                                && "cash diff".equals(request.reason())
                                && "client".equals(request.operatorId())));
    }

    @Test
    void exportSettlementBindsCurrentOperatorSettlementIdAndBody() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(billingApplicationService.exportSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(401L), any())).thenReturn(settlement(401L, date, SettlementStatus.CONFIRMED, "1001"));

        mockMvc.perform(post("/api/billing/settlements/401/export")
                        .header("Authorization", CurrentUserResolverConfig.CASHIER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exportFormat\":\"XLSX\",\"operatorId\":\"client\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(401));

        verify(billingApplicationService).exportSettlementForOperator(eq(CurrentUserResolverConfig.CASHIER_USER),
                eq(401L), argThat((ExportSettlementRequest request) ->
                        "XLSX".equals(request.exportFormat())
                                && "client".equals(request.operatorId())));
    }

    private ChargeBillResponse chargeBill() {
        return new ChargeBillResponse(99L, "BILL99", BillingBusinessType.REGISTRATION, 10L, 7L,
                new BigDecimal("20.00"), BigDecimal.ZERO, ChargeBillStatus.UNPAID, null, 0L);
    }

    private RefundResponse refund() {
        return new RefundResponse(201L, "RF201", 99L, 100L, BillingBusinessType.REGISTRATION, 10L, 7L,
                new BigDecimal("5.00"), RefundStatus.APPLIED, "退费", null, null, null, LocalDateTime.now(),
                null, null, 0L);
    }

    private RefundResponse refundWithStatus(Long id, RefundStatus status) {
        return new RefundResponse(id, "RF" + id, 99L, 100L, BillingBusinessType.REGISTRATION, 10L, 7L,
                new BigDecimal("5.00"), status, "退费", null, null, null, LocalDateTime.now(),
                null, null, 0L);
    }

    private InvoiceResponse invoice(Long id, Long chargeBillId) {
        LocalDateTime now = LocalDateTime.now();
        return new InvoiceResponse(id, "INV" + id, chargeBillId, InvoiceStatus.ISSUED, now, 1, now, 0L);
    }

    private SettlementResponse settlement(Long id, LocalDate date, SettlementStatus status, String confirmedBy) {
        return new SettlementResponse(id, date, new BigDecimal("20.00"), new BigDecimal("5.00"), 1, 1, 0,
                status, status == SettlementStatus.CONFIRMED ? LocalDateTime.now() : null, confirmedBy, 0L);
    }

    @TestConfiguration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {
        static final String USER_TOKEN = "Bearer user-token";
        static final String CASHIER_TOKEN = "Bearer cashier-token";
        static final String ADMIN_TOKEN = "Bearer admin-token";
        static final CurrentUserInfo TEST_USER = new CurrentUserInfo(
                1L, "PATIENT", Set.of("PATIENT"), 7L, null, null, null, "default", 0L, 0L);
        static final CurrentUserInfo CASHIER_USER = new CurrentUserInfo(
                1001L, "CASHIER", Set.of("CASHIER"), null, 11L, null, null, "default", 0L, 0L);
        static final CurrentUserInfo ADMIN_USER = new CurrentUserInfo(
                1002L, "ADMIN", Set.of("ADMIN"), null, 12L, null, null, "default", 0L, 0L);

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(CurrentUser.class)
                            && parameter.getParameterType().equals(CurrentUserInfo.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                    if (request == null) {
                        return null;
                    }
                    String authorization = request.getHeader("Authorization");
                    if (USER_TOKEN.equals(authorization)) {
                        return TEST_USER;
                    }
                    if (CASHIER_TOKEN.equals(authorization)) {
                        return CASHIER_USER;
                    }
                    if (ADMIN_TOKEN.equals(authorization)) {
                        return ADMIN_USER;
                    }
                    return null;
                }
            });
        }
    }
}

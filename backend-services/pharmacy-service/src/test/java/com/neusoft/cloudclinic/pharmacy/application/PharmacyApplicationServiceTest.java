package com.neusoft.cloudclinic.pharmacy.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseItem;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnRecord;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyInventoryItem;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPrescriptionPaidEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyRefundTerminalEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.BillingRefundResponse;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompletePharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseItemRequest;
import com.neusoft.cloudclinic.pharmacy.dto.PrepareDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.RequestPharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseOrderRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyReturnRecordRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyInventoryItemRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PharmacyApplicationServiceTest {

    private final DispenseOrderRepository orderRepository = mock(DispenseOrderRepository.class);
    private final DispenseItemRepository itemRepository = mock(DispenseItemRepository.class);
    private final PharmacyReturnRecordRepository returnRecordRepository = mock(PharmacyReturnRecordRepository.class);
    private final PharmacyInventoryItemRepository inventoryRepository = mock(PharmacyInventoryItemRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final PharmacyOutboxEventPublisher outboxEventPublisher = mock(PharmacyOutboxEventPublisher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final PharmacyApplicationService service = new PharmacyApplicationService(
            orderRepository, itemRepository, returnRecordRepository, inventoryRepository, inboxEventRepository,
            outboxEventPublisher, billingServiceClient, archiveReadinessClient, notificationPublishClient);

    @Test
    void applyPrescriptionPaidCreatesWaitingOrderIdempotently() {
        when(orderRepository.findByPrescriptionId(101L)).thenReturn(Optional.empty());
        when(orderRepository.save(any(DispenseOrder.class))).thenAnswer(invocation -> {
            DispenseOrder saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 501L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });
        when(itemRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var created = service.applyPrescriptionPaid(paidEvent());

        assertThat(created.status()).isEqualTo(DispenseStatus.WAITING);
        assertThat(created.prescriptionId()).isEqualTo(101L);
        assertThat(created.items()).hasSize(1);
        verify(orderRepository).save(any(DispenseOrder.class));
        verify(itemRepository).saveAll(any());
    }

    @Test
    void applyPrescriptionPaidReturnsExistingOrderWithoutDuplicating() {
        DispenseOrder existing = order(501L, DispenseStatus.WAITING);
        when(orderRepository.findByPrescriptionId(101L)).thenReturn(Optional.of(existing));
        when(itemRepository.findByDispenseOrderIdOrderByIdAsc(501L)).thenReturn(List.of(item(1L, 501L)));

        var response = service.applyPrescriptionPaid(paidEvent());

        assertThat(response.id()).isEqualTo(501L);
        assertThat(response.items()).hasSize(1);
        verify(orderRepository, never()).save(any());
        verify(itemRepository, never()).saveAll(any());
    }

    @Test
    void queueReturnsActiveOrdersByDefaultAndCanFilterStatus() {
        when(orderRepository.findByStatusInOrderByCreatedAtAsc(List.of(
                DispenseStatus.WAITING, DispenseStatus.PREPARING, DispenseStatus.PREPARED)))
                .thenReturn(List.of(order(501L, DispenseStatus.WAITING)));
        when(orderRepository.findByStatusOrderByCreatedAtAsc(DispenseStatus.PREPARED))
                .thenReturn(List.of(order(502L, DispenseStatus.PREPARED)));

        assertThat(service.queue(staffUser(), null)).extracting("status").containsExactly(DispenseStatus.WAITING);
        assertThat(service.queue(staffUser(), DispenseStatus.PREPARED)).extracting("id").containsExactly(502L);
    }

    @Test
    void prepareMovesWaitingOrderToPrepared() {
        DispenseOrder order = order(501L, DispenseStatus.WAITING);
        when(orderRepository.findById(501L)).thenReturn(Optional.of(order));
        when(itemRepository.findByDispenseOrderIdOrderByIdAsc(501L)).thenReturn(List.of(item(1L, 501L)));
        when(inventoryRepository.findByDrugId(6101L)).thenReturn(Optional.of(inventory(6101L, 10, 0)));

        var prepared = service.prepare(501L, staffUser(), new PrepareDispenseRequest("药品已核对"));

        assertThat(prepared.status()).isEqualTo(DispenseStatus.PREPARED);
        assertThat(prepared.preparedByStaffId()).isEqualTo(401L);
        assertThat(prepared.preparedAt()).isNotNull();
    }

    @Test
    void completeRequiresPreparedAndPublishesDispenseCompletedEvent() {
        DispenseOrder order = order(501L, DispenseStatus.PREPARED);
        when(orderRepository.findById(501L)).thenReturn(Optional.of(order));
        when(itemRepository.findByDispenseOrderIdOrderByIdAsc(501L)).thenReturn(List.of(item(1L, 501L)));
        when(inventoryRepository.findByDrugId(6101L)).thenReturn(Optional.of(inventory(6101L, 10, 2)));

        var completed = service.complete(501L, staffUser(), new CompleteDispenseRequest("患者已取药"));

        assertThat(completed.status()).isEqualTo(DispenseStatus.DISPENSED);
        assertThat(completed.dispensedByStaffId()).isEqualTo(401L);
        verify(outboxEventPublisher).publish(eq("DispenseCompletedEvent"), eq("DispenseOrder"), eq(501L),
                eq(0L), eq("pharmacy.dispense.completed.v1"), anyMap());
    }

    @Test
    void invalidStateTransitionsAreRejected() {
        when(orderRepository.findById(501L)).thenReturn(Optional.of(order(501L, DispenseStatus.WAITING)));

        assertThatThrownBy(() -> service.complete(501L, staffUser(), new CompleteDispenseRequest(null)))
                .isInstanceOf(BusinessException.class);

        when(orderRepository.findById(502L)).thenReturn(Optional.of(order(502L, DispenseStatus.DISPENSED)));
        assertThatThrownBy(() -> service.prepare(502L, staffUser(), new PrepareDispenseRequest(null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void listMineRequiresPatientIdentity() {
        assertThatThrownBy(() -> service.listMine(null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void patientCannotAccessOrOperatePharmacyWorkspace() {
        assertThatThrownBy(() -> service.queue(patientUser(), null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getOrder(patientUser(), 501L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.inventory(patientUser(), "ACTIVE")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.prepare(501L, patientUser(), new PrepareDispenseRequest(null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.complete(501L, patientUser(), new CompleteDispenseRequest(null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.requestReturn(501L, patientUser(),
                new RequestPharmacyReturnRequest("患者退药"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.listReturns(patientUser(), 501L)).isInstanceOf(BusinessException.class);

        verify(orderRepository, never()).findById(501L);
        verify(inventoryRepository, never()).findByStatusOrderByDrugNameAsc("ACTIVE");
    }

    @Test
    void returnRequestsBillingRefundAndCompletesFromRefundTerminalEvent() {
        DispenseOrder order = order(501L, DispenseStatus.DISPENSED);
        when(orderRepository.findById(501L)).thenReturn(Optional.of(order));
        when(returnRecordRepository.save(any(PharmacyReturnRecord.class))).thenAnswer(invocation -> {
            PharmacyReturnRecord saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 701L);
            ReflectionTestUtils.setField(saved, "version", 0L);
            return saved;
        });
        when(billingServiceClient.applyRefund(eq(810101L), eq(new BigDecimal("28.00")), eq("患者退药"),
                eq("401"), eq("PHARMACY_RETURN"), eq(701L), eq("pharmacy-return-701"),
                eq("pharmacy-return-701")))
                .thenReturn(new BillingRefundResponse(801L, "RF801", 810101L, 820101L,
                        "PHARMACY_RETURN", 701L, 1001L, new BigDecimal("28.00"), "APPLIED"));

        var requested = service.requestReturn(501L, staffUser(), new RequestPharmacyReturnRequest("患者退药"));

        assertThat(requested.status()).isEqualTo(PharmacyReturnStatus.RETURN_REQUESTED);
        assertThat(requested.refundRecordId()).isEqualTo(801L);
        assertThat(order.getReturnStatus()).isEqualTo(PharmacyReturnStatus.RETURN_REQUESTED);
        verify(outboxEventPublisher).publish(eq("PharmacyReturnRequestedEvent"), eq("PharmacyReturnRecord"),
                eq(701L), eq(0L), eq("pharmacy.return.requested.v1"), anyMap());

        PharmacyReturnRecord record = returnRecord(701L, 501L, PharmacyReturnStatus.RETURN_REQUESTED);
        record.setRefundRecordId(801L);
        when(returnRecordRepository.findById(701L)).thenReturn(Optional.of(record));

        assertThatThrownBy(() -> service.completeReturn(701L, staffUser(),
                new CompletePharmacyReturnRequest(801L, null))).isInstanceOf(BusinessException.class);

        var completed = service.applyRefundTerminal(new ApplyRefundTerminalEventRequest(
                "refund-event-801", "RefundSucceededEvent", 801L, 810101L, 820101L,
                "PHARMACY_RETURN", 701L, 1001L, new BigDecimal("28.00"), "SUCCEEDED",
                "billing-service", "refund-event-801", "trace-rf"));

        assertThat(completed.status()).isEqualTo(PharmacyReturnStatus.RETURNED);
        assertThat(completed.refundRecordId()).isEqualTo(801L);
        verify(outboxEventPublisher).publish(eq("PharmacyReturnCompletedEvent"), eq("PharmacyReturnRecord"),
                eq(701L), eq(0L), eq("pharmacy.return.completed.v1"), anyMap());
    }

    private ApplyPrescriptionPaidEventRequest paidEvent() {
        return new ApplyPrescriptionPaidEventRequest("evt-1", 101L, "RX101", 90011L, 80001L, 70001L,
                1001L, 301L, 12L, 810101L, 820101L, new BigDecimal("28.00"), LocalDateTime.now(),
                List.of(new DispenseItemRequest(6101L, "阿莫西林胶囊", "0.5g", "口服", "每日三次",
                        3, 2, new BigDecimal("14.00"), null, "饭后服用")), "trace-rx-paid");
    }

    private DispenseOrder order(Long id, DispenseStatus status) {
        DispenseOrder order = new DispenseOrder();
        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "version", 0L);
        order.setDispenseNo("DP" + id);
        order.setStatus(status);
        order.setPrescriptionId(101L);
        order.setPrescriptionNo("RX101");
        order.setVisitCaseId(80001L);
        order.setPatientId(1001L);
        order.setChargeBillId(810101L);
        order.setPaymentRecordId(820101L);
        order.setPaidAmount(new BigDecimal("28.00"));
        order.setPaidAt(LocalDateTime.now());
        return order;
    }

    private DispenseItem item(Long id, Long orderId) {
        DispenseItem item = new DispenseItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setDispenseOrderId(orderId);
        item.setDrugId(6101L);
        item.setDrugName("阿莫西林胶囊");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("14.00"));
        item.setAmount(new BigDecimal("28.00"));
        return item;
    }

    private PharmacyInventoryItem inventory(Long drugId, int stock, int locked) {
        PharmacyInventoryItem item = new PharmacyInventoryItem();
        ReflectionTestUtils.setField(item, "id", drugId);
        ReflectionTestUtils.setField(item, "version", 0L);
        item.setDrugId(drugId);
        item.setDrugName("阿莫西林胶囊");
        item.setStockQuantity(stock);
        item.setLockedQuantity(locked);
        item.setUnit("盒");
        item.setAutoDispenseEnabled(true);
        item.setStatus("ACTIVE");
        return item;
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "PHARMACY", Set.of("PHARMACY"), null,
                401L, 12L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(3L, "PATIENT", Set.of("PATIENT"), 1001L,
                null, null, null, "default", 1L, 1L);
    }

    private PharmacyReturnRecord returnRecord(Long id, Long orderId, PharmacyReturnStatus status) {
        PharmacyReturnRecord record = new PharmacyReturnRecord();
        ReflectionTestUtils.setField(record, "id", id);
        ReflectionTestUtils.setField(record, "version", 0L);
        record.setReturnNo("PR" + id);
        record.setDispenseOrderId(orderId);
        record.setPrescriptionId(101L);
        record.setPatientId(1001L);
        record.setChargeBillId(810101L);
        record.setPaymentRecordId(820101L);
        record.setReason("患者退药");
        record.setStatus(status);
        record.setRequestedAt(LocalDateTime.now());
        return record;
    }
}

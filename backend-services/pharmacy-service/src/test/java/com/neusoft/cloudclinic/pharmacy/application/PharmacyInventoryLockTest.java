package com.neusoft.cloudclinic.pharmacy.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseItem;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyInventoryItem;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnRecord;
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PrescriptionDispenseCancellation;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompletePharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseOrderResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryRequest;
import com.neusoft.cloudclinic.pharmacy.dto.PharmacyInventoryResponse;
import com.neusoft.cloudclinic.pharmacy.dto.PrepareDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseOrderRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyInventoryItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyReturnRecordRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PrescriptionDispenseCancellationRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class PharmacyInventoryLockTest {

    private static final CurrentUserInfo OPERATOR = new CurrentUserInfo(1L, "PHARMACY", Set.of("PHARMACY"),
            null, 99L, null, null, "default", 1, 1);

    private final DispenseOrderRepository dispenseOrderRepository = mock(DispenseOrderRepository.class);
    private final DispenseItemRepository dispenseItemRepository = mock(DispenseItemRepository.class);
    private final PharmacyReturnRecordRepository returnRecordRepository = mock(PharmacyReturnRecordRepository.class);
    private final PrescriptionDispenseCancellationRepository cancellationRepository =
            mock(PrescriptionDispenseCancellationRepository.class);
    private final PharmacyInventoryItemRepository inventoryRepository = mock(PharmacyInventoryItemRepository.class);
    private final InboxEventRepository inboxEventRepository = mock(InboxEventRepository.class);
    private final PharmacyOutboxEventPublisher outboxEventPublisher = mock(PharmacyOutboxEventPublisher.class);
    private final PharmacyOutboxDispatcher outboxDispatcher = mock(PharmacyOutboxDispatcher.class);
    private final BillingServiceClient billingServiceClient = mock(BillingServiceClient.class);
    private final MedicalRecordArchiveReadinessClient archiveReadinessClient =
            mock(MedicalRecordArchiveReadinessClient.class);
    private final PatientServiceClient patientServiceClient = mock(PatientServiceClient.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private final PharmacyApplicationService service = new PharmacyApplicationService(
            dispenseOrderRepository, dispenseItemRepository, returnRecordRepository, cancellationRepository,
            inventoryRepository, inboxEventRepository, outboxEventPublisher, outboxDispatcher,
            billingServiceClient, archiveReadinessClient, patientServiceClient, notificationPublishClient,
            idempotencyService);

    @Test
    void updateInventoryRejectsDisablingWhenLockedQuantityExists() {
        PharmacyInventoryItem item = inventoryItem(11L, 20, 5, "ACTIVE");
        when(inventoryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(item));

        BusinessException ex = catchThrowableOfType(
                BusinessException.class,
                () -> service.updateInventory(OPERATOR, 1L, inventoryRequest(11L, 30, "DISABLED")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("inventory has locked quantity and cannot be disabled");
        assertThat(item.getStatus()).isEqualTo("ACTIVE");
        verify(inventoryRepository).findByIdForUpdate(1L);
        verify(inventoryRepository, never()).findById(anyLong());
    }

    @Test
    void updateInventoryRejectsInvalidStatus() {
        PharmacyInventoryItem item = inventoryItem(11L, 20, 0, "ACTIVE");
        when(inventoryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(item));

        BusinessException ex = catchThrowableOfType(
                BusinessException.class,
                () -> service.updateInventory(OPERATOR, 1L, inventoryRequest(11L, 20, "archived")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(item.getStatus()).isEqualTo("ACTIVE");
        assertThat(item.getStockQuantity()).isEqualTo(20);
    }

    @Test
    void updateInventoryAllowsDisablingWhenNothingLockedAndNormalizesStatus() {
        PharmacyInventoryItem item = inventoryItem(11L, 20, 0, "ACTIVE");
        when(inventoryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(item));

        PharmacyInventoryResponse response = service.updateInventory(OPERATOR, 1L,
                inventoryRequest(11L, 20, " disabled "));

        assertThat(response.status()).isEqualTo("DISABLED");
        assertThat(item.getStatus()).isEqualTo("DISABLED");
        assertThat(item.getStockQuantity()).isEqualTo(20);
    }

    @Test
    void disableInventoryLocksRowAndRejectsLockedQuantity() {
        PharmacyInventoryItem item = inventoryItem(11L, 20, 2, "ACTIVE");
        when(inventoryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(item));

        BusinessException ex = catchThrowableOfType(
                BusinessException.class, () -> service.disableInventory(OPERATOR, 1L));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("inventory has locked quantity and cannot be disabled");
        assertThat(item.getStatus()).isEqualTo("ACTIVE");
        verify(inventoryRepository).findByIdForUpdate(1L);
        verify(inventoryRepository, never()).findById(anyLong());
    }

    @Test
    void prepareLocksInventoriesInAscendingDrugIdOrder() {
        DispenseOrder order = dispenseOrder(100L, DispenseStatus.WAITING);
        List<DispenseItem> orderItems = List.of(
                dispenseItem(30L, 2),
                dispenseItem(10L, 3),
                dispenseItem(20L, 1));
        PharmacyInventoryItem inventory10 = inventoryItem(10L, 20, 0, "ACTIVE");
        PharmacyInventoryItem inventory20 = inventoryItem(20L, 20, 0, "ACTIVE");
        PharmacyInventoryItem inventory30 = inventoryItem(30L, 20, 0, "ACTIVE");
        when(dispenseOrderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(100L)).thenReturn(orderItems);
        when(inventoryRepository.findByDrugIdForUpdate(10L)).thenReturn(Optional.of(inventory10));
        when(inventoryRepository.findByDrugIdForUpdate(20L)).thenReturn(Optional.of(inventory20));
        when(inventoryRepository.findByDrugIdForUpdate(30L)).thenReturn(Optional.of(inventory30));

        DispenseOrderResponse response = service.prepare(100L, OPERATOR, new PrepareDispenseRequest("ok"));

        InOrder lockOrder = inOrder(inventoryRepository);
        lockOrder.verify(inventoryRepository).findByDrugIdForUpdate(10L);
        lockOrder.verify(inventoryRepository).findByDrugIdForUpdate(20L);
        lockOrder.verify(inventoryRepository).findByDrugIdForUpdate(30L);
        verify(inventoryRepository, never()).findByDrugId(anyLong());
        assertThat(response.status()).isEqualTo(DispenseStatus.PREPARED);
        assertThat(inventory10.getLockedQuantity()).isEqualTo(3);
        assertThat(inventory20.getLockedQuantity()).isEqualTo(1);
        assertThat(inventory30.getLockedQuantity()).isEqualTo(2);
    }

    @Test
    void completeConsumesLockedStockInAscendingDrugIdOrder() {
        DispenseOrder order = dispenseOrder(200L, DispenseStatus.PREPARED);
        List<DispenseItem> orderItems = List.of(
                dispenseItem(30L, 2),
                dispenseItem(10L, 3),
                dispenseItem(20L, 1));
        when(dispenseOrderRepository.findById(200L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(200L)).thenReturn(orderItems);
        when(inventoryRepository.consumeLockedStock(anyLong(), anyInt())).thenReturn(1);

        DispenseOrderResponse response = service.complete(200L, OPERATOR, new CompleteDispenseRequest("done"));

        InOrder consumeOrder = inOrder(inventoryRepository);
        consumeOrder.verify(inventoryRepository).consumeLockedStock(10L, 3);
        consumeOrder.verify(inventoryRepository).consumeLockedStock(20L, 1);
        consumeOrder.verify(inventoryRepository).consumeLockedStock(30L, 2);
        verify(inventoryRepository, never()).findByDrugId(anyLong());
        verify(inventoryRepository, never()).findById(anyLong());
        assertThat(response.status()).isEqualTo(DispenseStatus.DISPENSED);
    }

    @Test
    void completeRejectsConsumeWhenAtomicUpdateReturnsZero() {
        DispenseOrder order = dispenseOrder(201L, DispenseStatus.PREPARED);
        when(dispenseOrderRepository.findById(201L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(201L))
                .thenReturn(List.of(dispenseItem(10L, 3)));
        when(inventoryRepository.consumeLockedStock(10L, 3)).thenReturn(0);

        BusinessException ex = catchThrowableOfType(
                BusinessException.class,
                () -> service.complete(201L, OPERATOR, new CompleteDispenseRequest(null)));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).contains("insufficient");
        verify(inventoryRepository).consumeLockedStock(10L, 3);
        verify(inventoryRepository, never()).save(any());
    }

    @Test
    void cancelDispenseReleasesLockedInventoriesInAscendingDrugIdOrder() {
        PrescriptionDispenseCancellation state = new PrescriptionDispenseCancellation();
        state.setPrescriptionId(10L);
        DispenseOrder order = dispenseOrder(300L, DispenseStatus.PREPARED);
        order.setPrescriptionId(10L);
        List<DispenseItem> orderItems = List.of(
                dispenseItem(30L, 2),
                dispenseItem(10L, 3),
                dispenseItem(20L, 1));
        PharmacyInventoryItem inventory10 = inventoryItem(10L, 20, 5, "ACTIVE");
        PharmacyInventoryItem inventory20 = inventoryItem(20L, 20, 1, "ACTIVE");
        PharmacyInventoryItem inventory30 = inventoryItem(30L, 20, 4, "ACTIVE");
        when(cancellationRepository.lockByPrescriptionId(10L)).thenReturn(Optional.of(state));
        when(dispenseOrderRepository.findByPrescriptionId(10L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(300L)).thenReturn(orderItems);
        when(inventoryRepository.findByDrugIdForUpdate(10L)).thenReturn(Optional.of(inventory10));
        when(inventoryRepository.findByDrugIdForUpdate(20L)).thenReturn(Optional.of(inventory20));
        when(inventoryRepository.findByDrugIdForUpdate(30L)).thenReturn(Optional.of(inventory30));

        service.cancelDispenseForPrescription(10L, "patient refunded", 55L);

        InOrder releaseOrder = inOrder(inventoryRepository);
        releaseOrder.verify(inventoryRepository).findByDrugIdForUpdate(10L);
        releaseOrder.verify(inventoryRepository).findByDrugIdForUpdate(20L);
        releaseOrder.verify(inventoryRepository).findByDrugIdForUpdate(30L);
        assertThat(inventory10.getLockedQuantity()).isEqualTo(2);
        assertThat(inventory20.getLockedQuantity()).isZero();
        assertThat(inventory30.getLockedQuantity()).isEqualTo(2);
        assertThat(order.getStatus()).isEqualTo(DispenseStatus.CANCELLED);
    }

    @Test
    void completeReturnRestoresInventoriesInAscendingDrugIdOrder() {
        PharmacyReturnRecord record = new PharmacyReturnRecord();
        record.setDispenseOrderId(400L);
        record.setStatus(PharmacyReturnStatus.MANUAL_REQUIRED);
        DispenseOrder order = dispenseOrder(400L, DispenseStatus.DISPENSED);
        List<DispenseItem> orderItems = List.of(
                dispenseItem(30L, 2),
                dispenseItem(10L, 3),
                dispenseItem(20L, 1));
        PharmacyInventoryItem inventory10 = inventoryItem(10L, 20, 0, "ACTIVE");
        PharmacyInventoryItem inventory20 = inventoryItem(20L, 20, 0, "ACTIVE");
        PharmacyInventoryItem inventory30 = inventoryItem(30L, 20, 0, "ACTIVE");
        when(returnRecordRepository.findById(700L)).thenReturn(Optional.of(record));
        when(dispenseOrderRepository.findById(400L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(400L)).thenReturn(orderItems);
        when(inventoryRepository.findByDrugIdForUpdate(10L)).thenReturn(Optional.of(inventory10));
        when(inventoryRepository.findByDrugIdForUpdate(20L)).thenReturn(Optional.of(inventory20));
        when(inventoryRepository.findByDrugIdForUpdate(30L)).thenReturn(Optional.of(inventory30));

        service.completeReturn(700L, OPERATOR, new CompletePharmacyReturnRequest(55L, "returned"));

        InOrder restoreOrder = inOrder(inventoryRepository);
        restoreOrder.verify(inventoryRepository).findByDrugIdForUpdate(10L);
        restoreOrder.verify(inventoryRepository).findByDrugIdForUpdate(20L);
        restoreOrder.verify(inventoryRepository).findByDrugIdForUpdate(30L);
        assertThat(inventory10.getStockQuantity()).isEqualTo(23);
        assertThat(inventory20.getStockQuantity()).isEqualTo(21);
        assertThat(inventory30.getStockQuantity()).isEqualTo(22);
        assertThat(order.getReturnStatus()).isEqualTo(PharmacyReturnStatus.RETURNED);
    }

    private PharmacyInventoryItem inventoryItem(Long drugId, int stockQuantity, int lockedQuantity, String status) {
        PharmacyInventoryItem item = new PharmacyInventoryItem();
        item.setDrugId(drugId);
        item.setDrugName("drug-" + drugId);
        item.setStockQuantity(stockQuantity);
        item.setLockedQuantity(lockedQuantity);
        item.setUnit("盒");
        item.setAutoDispenseEnabled(true);
        item.setStatus(status);
        return item;
    }

    private PharmacyInventoryRequest inventoryRequest(Long drugId, int stockQuantity, String status) {
        return new PharmacyInventoryRequest(drugId, "drug-" + drugId, stockQuantity, 0, "盒", true, status);
    }

    private DispenseOrder dispenseOrder(Long id, DispenseStatus status) {
        DispenseOrder order = new DispenseOrder();
        ReflectionTestUtils.setField(order, "id", id);
        order.setDispenseNo("DP" + id);
        order.setStatus(status);
        order.setPrescriptionNo("RX" + id);
        order.setPrescriptionId(id);
        order.setVisitCaseId(id);
        order.setPatientId(7L);
        order.setPaidAmount(new BigDecimal("10.00"));
        return order;
    }

    private DispenseItem dispenseItem(Long drugId, int quantity) {
        DispenseItem item = new DispenseItem();
        item.setDrugId(drugId);
        item.setDrugName("drug-" + drugId);
        item.setQuantity(quantity);
        item.setUnitPrice(new BigDecimal("1.00"));
        item.setAmount(new BigDecimal(quantity));
        return item;
    }
}

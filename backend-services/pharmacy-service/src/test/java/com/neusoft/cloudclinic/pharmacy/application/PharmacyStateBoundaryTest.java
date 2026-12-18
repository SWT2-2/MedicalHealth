package com.neusoft.cloudclinic.pharmacy.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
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
import com.neusoft.cloudclinic.pharmacy.domain.PharmacyReturnStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PrescriptionDispenseCancellation;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPrescriptionPaidEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseItemRequest;
import com.neusoft.cloudclinic.pharmacy.dto.PrepareDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.RequestPharmacyReturnRequest;
import com.neusoft.cloudclinic.pharmacy.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseOrderRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyInventoryItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyReturnRecordRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PrescriptionDispenseCancellationRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Task 25: state-machine and resource boundary guards of {@link PharmacyApplicationService}.
 *
 * <p>Each case pins the concrete {@link ErrorCode}, the untouched order/inventory/return state and
 * the downstream effects that must never fire (inventory consumption, billing refund, outbox
 * publishes), so a regression that turns a hard guard into a silent no-op fails here.</p>
 */
class PharmacyStateBoundaryTest {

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
    void prepareRejectsDispenseWhenInventoryCannotCoverTheOrderedQuantity() {
        DispenseOrder order = dispenseOrder(100L, DispenseStatus.WAITING);
        DispenseItem orderItem = dispenseItem(10L, "阿莫西林胶囊", 5);
        PharmacyInventoryItem inventory = inventoryItem(10L, "阿莫西林胶囊", 4, 3, "ACTIVE");
        when(dispenseOrderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(100L)).thenReturn(List.of(orderItem));
        when(inventoryRepository.findByDrugIdForUpdate(10L)).thenReturn(Optional.of(inventory));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.prepare(100L, OPERATOR, new PrepareDispenseRequest("请备药")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("insufficient pharmacy inventory for 阿莫西林胶囊");
        // 4 on hand - 3 already locked = 1 available, the order asks for 5: nothing may be reserved.
        assertThat(inventory.getLockedQuantity()).isEqualTo(3);
        assertThat(inventory.getStockQuantity()).isEqualTo(4);
        assertThat(order.getStatus()).isNotEqualTo(DispenseStatus.PREPARED);
        assertThat(order.getPreparedAt()).isNull();
        assertThat(order.getPreparedByStaffId()).isNull();
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void prepareRejectsDispenseWhenInventoryIsDisabled() {
        DispenseOrder order = dispenseOrder(101L, DispenseStatus.WAITING);
        DispenseItem orderItem = dispenseItem(10L, "阿莫西林胶囊", 1);
        PharmacyInventoryItem inventory = inventoryItem(10L, "阿莫西林胶囊", 20, 0, "DISABLED");
        when(dispenseOrderRepository.findById(101L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(101L)).thenReturn(List.of(orderItem));
        when(inventoryRepository.findByDrugIdForUpdate(10L)).thenReturn(Optional.of(inventory));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.prepare(101L, OPERATOR, new PrepareDispenseRequest(null)));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("pharmacy inventory is disabled for 阿莫西林胶囊");
        assertThat(inventory.getLockedQuantity()).isZero();
        assertThat(inventory.getStatus()).isEqualTo("DISABLED");
        assertThat(order.getStatus()).isNotEqualTo(DispenseStatus.PREPARED);
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void completeRejectsDispensingAnOrderThatWasAlreadyDispensed() {
        DispenseOrder order = dispenseOrder(200L, DispenseStatus.DISPENSED);
        when(dispenseOrderRepository.findById(200L)).thenReturn(Optional.of(order));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.complete(200L, OPERATOR, new CompleteDispenseRequest("重复发药")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("dispense order is not prepared");
        assertThat(order.getStatus()).isEqualTo(DispenseStatus.DISPENSED);
        assertThat(order.getDispensedAt()).isNull();
        assertThat(order.getDispensedByStaffId()).isNull();
        verify(inventoryRepository, never()).consumeLockedStock(anyLong(), anyInt());
        verify(dispenseItemRepository, never()).findByDispenseOrderIdOrderByIdAsc(anyLong());
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
        verify(archiveReadinessClient, never()).markDispenseCompleted(any());
    }

    @Test
    void requestReturnRejectsOrderThatWasNeverDispensed() {
        DispenseOrder order = dispenseOrder(300L, DispenseStatus.PREPARED);
        order.setReturnStatus(PharmacyReturnStatus.NONE);
        when(dispenseOrderRepository.findById(300L)).thenReturn(Optional.of(order));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.requestReturn(300L, OPERATOR, new RequestPharmacyReturnRequest("患者要求退药")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("only dispensed orders can be returned");
        assertThat(order.getReturnStatus()).isEqualTo(PharmacyReturnStatus.NONE);
        assertThat(order.getStatus()).isEqualTo(DispenseStatus.PREPARED);
        verify(returnRecordRepository, never()).save(any());
        verify(billingServiceClient, never()).applyRefund(any(), any(), any(), any(), any(), any(), any(), any());
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void requestReturnRejectsDuplicateReturnThatIsStillInFlight() {
        DispenseOrder order = dispenseOrder(301L, DispenseStatus.DISPENSED);
        order.setReturnStatus(PharmacyReturnStatus.RETURN_REQUESTED);
        when(dispenseOrderRepository.findById(301L)).thenReturn(Optional.of(order));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.requestReturn(301L, OPERATOR, new RequestPharmacyReturnRequest("重复退药")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("return already exists");
        assertThat(order.getReturnStatus()).isEqualTo(PharmacyReturnStatus.RETURN_REQUESTED);
        verify(returnRecordRepository, never()).save(any());
        verify(billingServiceClient, never()).applyRefund(any(), any(), any(), any(), any(), any(), any(), any());
        verify(outboxEventPublisher, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    void requestReturnRejectsOrderThatWasAlreadyReturned() {
        DispenseOrder order = dispenseOrder(302L, DispenseStatus.DISPENSED);
        order.setReturnStatus(PharmacyReturnStatus.RETURNED);
        when(dispenseOrderRepository.findById(302L)).thenReturn(Optional.of(order));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.requestReturn(302L, OPERATOR, new RequestPharmacyReturnRequest("再次退药")));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThat(ex.getDetailMessage()).isEqualTo("return already exists");
        assertThat(order.getReturnStatus()).isEqualTo(PharmacyReturnStatus.RETURNED);
        verify(returnRecordRepository, never()).findById(anyLong());
        verify(returnRecordRepository, never()).save(any());
        verify(billingServiceClient, never()).applyRefund(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void paidEventWithoutAnyDispenseItemIsRejectedByInputContract() {
        ApplyPrescriptionPaidEventRequest request = paidEvent(List.of());

        Set<ConstraintViolation<ApplyPrescriptionPaidEventRequest>> violations = validate(request);

        assertThat(violations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("items"));
        assertThat(violations).allMatch(violation -> violation.getMessage() != null);
    }

    @Test
    void paidEventWithIllegalItemQuantityIsRejectedByInputContract() {
        ApplyPrescriptionPaidEventRequest zeroQuantity = paidEvent(
                List.of(paidItem(10L, "阿莫西林胶囊", 0)));
        ApplyPrescriptionPaidEventRequest nullQuantity = paidEvent(
                List.of(paidItem(10L, "阿莫西林胶囊", null)));

        Set<ConstraintViolation<ApplyPrescriptionPaidEventRequest>> zeroViolations = validate(zeroQuantity);
        Set<ConstraintViolation<ApplyPrescriptionPaidEventRequest>> nullViolations = validate(nullQuantity);

        assertThat(zeroViolations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("items[0].quantity"));
        assertThat(nullViolations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("items[0].quantity"));
    }

    private <T> Set<ConstraintViolation<T>> validate(T value) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(value);
        }
    }

    private ApplyPrescriptionPaidEventRequest paidEvent(List<DispenseItemRequest> items) {
        return new ApplyPrescriptionPaidEventRequest("paid-event-10", 10L, "RX10", 500L, 20L, null, 7L, 99L,
                1L, 33L, 44L, new BigDecimal("12.00"), LocalDateTime.now(), items, "trace");
    }

    private DispenseItemRequest paidItem(Long drugId, String drugName, Integer quantity) {
        return new DispenseItemRequest(drugId, drugName, "0.5g", "口服", "每日三次", 5, quantity,
                new BigDecimal("4.00"), null, null);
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
        order.setChargeBillId(33L);
        order.setPaymentRecordId(44L);
        order.setPaidAmount(new BigDecimal("12.00"));
        return order;
    }

    private DispenseItem dispenseItem(Long drugId, String drugName, int quantity) {
        DispenseItem item = new DispenseItem();
        item.setDrugId(drugId);
        item.setDrugName(drugName);
        item.setQuantity(quantity);
        item.setUnitPrice(new BigDecimal("4.00"));
        item.setAmount(new BigDecimal("4.00").multiply(BigDecimal.valueOf(quantity)));
        return item;
    }

    private PharmacyInventoryItem inventoryItem(Long drugId, String drugName, int stockQuantity,
            int lockedQuantity, String status) {
        PharmacyInventoryItem item = new PharmacyInventoryItem();
        item.setDrugId(drugId);
        item.setDrugName(drugName);
        item.setStockQuantity(stockQuantity);
        item.setLockedQuantity(lockedQuantity);
        item.setUnit("盒");
        item.setAutoDispenseEnabled(true);
        item.setStatus(status);
        return item;
    }
}
package com.neusoft.cloudclinic.pharmacy.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseItem;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseOrder;
import com.neusoft.cloudclinic.pharmacy.domain.DispenseStatus;
import com.neusoft.cloudclinic.pharmacy.domain.PrescriptionDispenseCancellation;
import com.neusoft.cloudclinic.pharmacy.dto.ApplyPrescriptionPaidEventRequest;
import com.neusoft.cloudclinic.pharmacy.dto.CompleteDispenseRequest;
import com.neusoft.cloudclinic.pharmacy.dto.DispenseItemRequest;
import com.neusoft.cloudclinic.pharmacy.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.medicalrecord.MedicalRecordArchiveReadinessClient;
import com.neusoft.cloudclinic.pharmacy.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.DispenseOrderRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyInventoryItemRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PharmacyReturnRecordRepository;
import com.neusoft.cloudclinic.pharmacy.repository.PrescriptionDispenseCancellationRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** DEF-003: dispense orders gate visit-case archiving from creation through dispense/cancel. */
class PharmacyArchiveReadinessTest {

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

    private PharmacyApplicationService service;

    @BeforeEach
    void setUp() {
        service = new PharmacyApplicationService(dispenseOrderRepository, dispenseItemRepository,
                returnRecordRepository, cancellationRepository, inventoryRepository, inboxEventRepository,
                outboxEventPublisher, outboxDispatcher, billingServiceClient, archiveReadinessClient,
                patientServiceClient, notificationPublishClient, idempotencyService);
        when(dispenseOrderRepository.save(any(DispenseOrder.class))).thenAnswer(invocation -> {
            DispenseOrder order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 900L);
            ReflectionTestUtils.setField(order, "version", 0L);
            return order;
        });
        when(dispenseItemRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(inventoryRepository.consumeLockedStock(anyLong(), anyInt())).thenReturn(1);
        when(inboxEventRepository.existsByEventIdAndHandlerName(anyString(), anyString())).thenReturn(false);
        when(patientServiceClient.patientName(anyLong(), any())).thenReturn("张三");
    }

    @Test
    void creatingDispenseOrderReportsDispenseIncomplete() {
        PrescriptionDispenseCancellation state = new PrescriptionDispenseCancellation();
        state.setPrescriptionId(600L);
        when(cancellationRepository.lockByPrescriptionId(600L)).thenReturn(Optional.of(state));
        when(dispenseOrderRepository.findByPrescriptionId(600L)).thenReturn(Optional.empty());
        ApplyPrescriptionPaidEventRequest request = new ApplyPrescriptionPaidEventRequest(
                "evt-rx-paid-1", 600L, "RX600", 401L, 700L, 501L, 7L, 77L, 2L, 33L, 44L,
                new BigDecimal("12.00"), LocalDateTime.of(2026, 12, 20, 9, 0),
                List.of(new DispenseItemRequest(10L, "阿莫西林胶囊", "0.5g", "口服", "每日三次", 5, 2,
                        new BigDecimal("6.00"), null, null)), "trace");

        service.applyPrescriptionPaid(request);

        ArgumentCaptor<DispenseOrder> orderCaptor = ArgumentCaptor.forClass(DispenseOrder.class);
        verify(archiveReadinessClient).markDispensePending(orderCaptor.capture());
        assertThat(orderCaptor.getValue().getVisitCaseId()).isEqualTo(700L);
        assertThat(orderCaptor.getValue().getStatus()).isEqualTo(DispenseStatus.WAITING);
        verify(archiveReadinessClient, never()).markDispenseCompleted(any());
    }

    @Test
    void completingDispenseDoesNotArchiveReadyWhileAnotherOrderIsUnfinished() {
        DispenseOrder order = order(200L, 700L, DispenseStatus.PREPARED);
        when(dispenseOrderRepository.findById(200L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(200L)).thenReturn(List.of(item()));
        when(dispenseOrderRepository.existsByVisitCaseIdAndStatusNotIn(eq(700L), anyCollection())).thenReturn(true);

        service.complete(200L, pharmacyUser(), new CompleteDispenseRequest("已发药"));

        assertThat(order.getStatus()).isEqualTo(DispenseStatus.DISPENSED);
        verify(archiveReadinessClient, never()).markDispenseCompleted(any());
    }

    @Test
    void completingLastDispenseOrderReportsDispenseCompleted() {
        DispenseOrder order = order(200L, 700L, DispenseStatus.PREPARED);
        when(dispenseOrderRepository.findById(200L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(200L)).thenReturn(List.of(item()));
        when(dispenseOrderRepository.existsByVisitCaseIdAndStatusNotIn(eq(700L), anyCollection())).thenReturn(false);

        service.complete(200L, pharmacyUser(), new CompleteDispenseRequest("已发药"));

        verify(archiveReadinessClient).markDispenseCompleted(order);
    }

    @Test
    void cancellingDispenseOrderReportsCompletedOnlyAfterAggregateCheck() {
        DispenseOrder order = order(300L, 700L, DispenseStatus.WAITING);
        PrescriptionDispenseCancellation state = new PrescriptionDispenseCancellation();
        state.setPrescriptionId(600L);
        when(cancellationRepository.lockByPrescriptionId(600L)).thenReturn(Optional.of(state));
        when(dispenseOrderRepository.findByPrescriptionId(600L)).thenReturn(Optional.of(order));
        when(dispenseItemRepository.findByDispenseOrderIdOrderByIdAsc(300L)).thenReturn(List.of());
        when(dispenseOrderRepository.existsByVisitCaseIdAndStatusNotIn(eq(700L), anyCollection())).thenReturn(false);

        service.cancelDispenseForPrescription(600L, "处方退费", 501L);

        assertThat(order.getStatus()).isEqualTo(DispenseStatus.CANCELLED);
        verify(archiveReadinessClient).markDispenseCompleted(order);
    }

    private DispenseOrder order(Long id, Long visitCaseId, DispenseStatus status) {
        DispenseOrder order = new DispenseOrder();
        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "version", 1L);
        order.setDispenseNo("DP" + id);
        order.setStatus(status);
        order.setPrescriptionId(600L);
        order.setPrescriptionNo("RX600");
        order.setVisitCaseId(visitCaseId);
        order.setPatientId(7L);
        order.setChargeBillId(33L);
        order.setPaymentRecordId(44L);
        order.setPaidAmount(new BigDecimal("12.00"));
        return order;
    }

    private DispenseItem item() {
        DispenseItem item = new DispenseItem();
        item.setDrugId(10L);
        item.setDrugName("阿莫西林胶囊");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("6.00"));
        item.setAmount(new BigDecimal("12.00"));
        return item;
    }

    private CurrentUserInfo pharmacyUser() {
        return new CurrentUserInfo(9001L, "PHARMACY", Set.of("PHARMACY"), null, 900L, 2L, null,
                "default", 1L, 1L);
    }
}

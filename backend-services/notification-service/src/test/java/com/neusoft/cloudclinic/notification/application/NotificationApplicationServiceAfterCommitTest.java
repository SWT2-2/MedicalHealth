package com.neusoft.cloudclinic.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.notification.domain.NotificationDelivery;
import com.neusoft.cloudclinic.notification.domain.NotificationRecord;
import com.neusoft.cloudclinic.notification.dto.NotificationPublishResult;
import com.neusoft.cloudclinic.notification.dto.NotificationRequestedEventRequest;
import com.neusoft.cloudclinic.notification.dto.NotificationWebSocketMessage;
import com.neusoft.cloudclinic.notification.repository.NotificationCursorRepository;
import com.neusoft.cloudclinic.notification.repository.NotificationDeliveryRepository;
import com.neusoft.cloudclinic.notification.repository.NotificationRecordRepository;
import com.neusoft.cloudclinic.notification.ws.NotificationSessionRegistry;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class NotificationApplicationServiceAfterCommitTest {

    private final NotificationRecordRepository recordRepository = mock(NotificationRecordRepository.class);
    private final NotificationDeliveryRepository deliveryRepository = mock(NotificationDeliveryRepository.class);
    private final NotificationCursorRepository cursorRepository = mock(NotificationCursorRepository.class);
    private final NotificationSessionRegistry sessionRegistry = mock(NotificationSessionRegistry.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationApplicationService service = new NotificationApplicationService(
            recordRepository, deliveryRepository, cursorRepository, sessionRegistry, idempotencyService);

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void notificationPushRunsOnlyAfterCommitWhenSynchronizationIsActive() {
        stubPublish();
        TransactionSynchronizationManager.initSynchronization();

        NotificationPublishResult result = service.handleNotificationRequested(request(), "idem-after-commit");

        assertThat(result.notificationId()).isEqualTo(9001L);
        assertThat(result.created()).isTrue();
        assertThat(result.topics()).containsExactly("user:7", "role:DOCTOR:department:3");
        verify(sessionRegistry, never()).push(any(), any());

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.get(0).afterCommit();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> topicsCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<NotificationWebSocketMessage> messageCaptor =
                ArgumentCaptor.forClass(NotificationWebSocketMessage.class);
        verify(sessionRegistry, times(1)).push(topicsCaptor.capture(), messageCaptor.capture());
        assertThat(topicsCaptor.getValue()).containsExactly("user:7", "role:DOCTOR:department:3");
        NotificationWebSocketMessage message = messageCaptor.getValue();
        assertThat(message.type()).isEqualTo("NOTIFICATION");
        assertThat(message.notification().notificationId()).isEqualTo(9001L);
        assertThat(message.topics()).containsExactly("user:7", "role:DOCTOR:department:3");
    }

    @Test
    void notificationPushDoesNotRunWhenTransactionRollsBack() {
        stubPublish();
        TransactionSynchronizationManager.initSynchronization();

        service.handleNotificationRequested(request(), "idem-rollback");

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.get(0).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        verify(sessionRegistry, never()).push(any(), any());
    }

    @Test
    void notificationPushRunsImmediatelyWithoutActiveSynchronization() {
        stubPublish();

        service.handleNotificationRequested(request(), "idem-no-transaction");

        verify(sessionRegistry, times(1)).push(any(), any());
    }

    private void stubPublish() {
        when(idempotencyService.execute(anyString(), anyString(), anyString(), any(),
                eq(NotificationPublishResult.class), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(5)).get());
        when(recordRepository.findByDeduplicationKey(anyString())).thenReturn(Optional.empty());
        when(recordRepository.save(any(NotificationRecord.class))).thenAnswer(invocation -> {
            NotificationRecord record = invocation.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 9001L);
            return record;
        });
        when(deliveryRepository.save(any(NotificationDelivery.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private NotificationRequestedEventRequest request() {
        return new NotificationRequestedEventRequest(
                "event-9001", "VisitCompletedEvent", null, null, "visit-service", null,
                7L, null, null, "DOCTOR", 3L, null,
                "Visit completed", "Follow-up required", "INFO", "VISIT", "1001", null);
    }
}

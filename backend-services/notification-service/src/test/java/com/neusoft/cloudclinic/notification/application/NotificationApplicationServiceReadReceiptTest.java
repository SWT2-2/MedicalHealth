package com.neusoft.cloudclinic.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.notification.domain.NotificationCursor;
import com.neusoft.cloudclinic.notification.domain.NotificationDelivery;
import com.neusoft.cloudclinic.notification.domain.NotificationDeliveryStatus;
import com.neusoft.cloudclinic.notification.domain.NotificationRecord;
import com.neusoft.cloudclinic.notification.domain.NotificationSeverity;
import com.neusoft.cloudclinic.notification.domain.NotificationStatus;
import com.neusoft.cloudclinic.notification.dto.NotificationResponse;
import com.neusoft.cloudclinic.notification.repository.NotificationCursorRepository;
import com.neusoft.cloudclinic.notification.repository.NotificationDeliveryRepository;
import com.neusoft.cloudclinic.notification.repository.NotificationRecordRepository;
import com.neusoft.cloudclinic.notification.ws.NotificationSessionRegistry;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

class NotificationApplicationServiceReadReceiptTest {

    private final NotificationRecordRepository recordRepository = mock(NotificationRecordRepository.class);
    private final NotificationDeliveryRepository deliveryRepository = mock(NotificationDeliveryRepository.class);
    private final NotificationCursorRepository cursorRepository = mock(NotificationCursorRepository.class);
    private final NotificationSessionRegistry sessionRegistry = mock(NotificationSessionRegistry.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationApplicationService service = new NotificationApplicationService(
            recordRepository, deliveryRepository, cursorRepository, sessionRegistry, idempotencyService);

    @Test
    void concurrentReadReceiptDuplicateInsertIsCaughtAndWinnerIsUpdatedToRead() {
        long accountId = 7L;
        long notificationId = 501L;
        CurrentUserInfo user = new CurrentUserInfo(accountId, "DOCTOR", Set.of("DOCTOR"),
                null, null, 3L, null, "tenant", 0L, 0L);

        NotificationRecord record = new NotificationRecord();
        ReflectionTestUtils.setField(record, "id", notificationId);
        record.setDeduplicationKey("dedup-read-501");
        record.setSourceService("visit-service");
        record.setNotificationType("GENERAL");
        record.setRecipientAccountId(accountId);
        record.setPrimaryTopic("user:" + accountId);
        record.setTitle("Read receipt race");
        record.setContent("Concurrent read receipt");
        record.setSeverity(NotificationSeverity.INFO);
        record.setStatus(NotificationStatus.UNREAD);
        when(recordRepository.findById(notificationId)).thenReturn(Optional.of(record));

        NotificationCursor cursor = new NotificationCursor();
        cursor.setAccountId(accountId);
        cursor.setLastSeenNotificationId(0L);
        when(cursorRepository.findByAccountId(accountId)).thenReturn(Optional.of(cursor));

        NotificationDelivery winner = new NotificationDelivery();
        ReflectionTestUtils.setField(winner, "id", 9001L);
        winner.setNotificationId(notificationId);
        winner.setTopic("read:account:" + accountId);
        winner.setStatus(NotificationDeliveryStatus.STORED);

        when(deliveryRepository.findFirstByNotificationIdAndTopicOrderByIdAsc(
                notificationId, "read:account:" + accountId))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(deliveryRepository.save(any(NotificationDelivery.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate (notification_id, topic)"))
                .thenReturn(winner);

        List<NotificationResponse> responses = service.markRead(user, List.of(notificationId));

        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).notificationId()).isEqualTo(notificationId);
        assertThat(responses.get(0).status()).isEqualTo(NotificationStatus.READ);
        assertThat(responses.get(0).readAt()).isNotNull();
        assertThat(record.getStatus()).isEqualTo(NotificationStatus.READ);
        assertThat(winner.getStatus()).isEqualTo(NotificationDeliveryStatus.READ);
        assertThat(winner.getReadAt()).isNotNull();
        verify(deliveryRepository, times(2)).save(any(NotificationDelivery.class));
    }
}

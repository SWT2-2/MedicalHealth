package com.neusoft.cloudclinic.notification.repository;

import com.neusoft.cloudclinic.notification.domain.NotificationRecord;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRecordRepository extends JpaRepository<NotificationRecord, Long> {

    Optional<NotificationRecord> findByDeduplicationKey(String deduplicationKey);

    List<NotificationRecord> findByRecipientAccountIdAndIdGreaterThanOrderByIdAsc(
            Long recipientAccountId, Long id, Pageable pageable);

    List<NotificationRecord> findByRecipientAccountIdOrderByIdDesc(Long recipientAccountId, Pageable pageable);

    @Query("""
            select distinct record
            from NotificationRecord record
            left join NotificationDelivery delivery on delivery.notificationId = record.id
            where record.id > :cursor
              and (record.recipientAccountId = :accountId or delivery.topic in :topics)
              and not exists (
                  select readDelivery.id
                  from NotificationDelivery readDelivery
                  where readDelivery.notificationId = record.id
                    and readDelivery.topic = :readTopic
                    and readDelivery.status = com.neusoft.cloudclinic.notification.domain.NotificationDeliveryStatus.READ
              )
            order by record.id asc
            """)
    List<NotificationRecord> findVisibleAfterCursor(@Param("accountId") Long accountId,
            @Param("topics") List<String> topics, @Param("readTopic") String readTopic,
            @Param("cursor") Long cursor, Pageable pageable);

    @Query("""
            select distinct record
            from NotificationRecord record
            left join NotificationDelivery delivery on delivery.notificationId = record.id
            where record.recipientAccountId = :accountId or delivery.topic in :topics
            order by record.id desc
            """)
    List<NotificationRecord> findVisibleLatest(@Param("accountId") Long accountId,
            @Param("topics") List<String> topics, Pageable pageable);
}

package com.neusoft.cloudclinic.notification.repository;

import com.neusoft.cloudclinic.notification.domain.NotificationDelivery;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {

    boolean existsByNotificationIdAndTopicIn(Long notificationId, List<String> topics);

    List<NotificationDelivery> findByNotificationId(Long notificationId);

    Optional<NotificationDelivery> findFirstByNotificationIdAndTopicOrderByIdAsc(Long notificationId, String topic);
}

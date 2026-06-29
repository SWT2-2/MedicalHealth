package com.neusoft.cloudclinic.notification.domain;

import com.neusoft.cloudclinic.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "notification_delivery", indexes = {
        @Index(name = "idx_notification_delivery_notification", columnList = "notification_id"),
        @Index(name = "idx_notification_delivery_topic", columnList = "topic")
})
public class NotificationDelivery extends BaseEntity {

    @Column(name = "notification_id", nullable = false)
    private Long notificationId;

    @Column(name = "topic", nullable = false, length = 128)
    private String topic;

    @Column(name = "delivered_account_id")
    private Long deliveredAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private NotificationDeliveryStatus status;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;
    @Column(name = "read_at")
    private LocalDateTime readAt;

    public Long getNotificationId() {
        return notificationId;
    }

    public void setNotificationId(Long notificationId) {
        this.notificationId = notificationId;
    }

    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    public Long getDeliveredAccountId() {
        return deliveredAccountId;
    }

    public void setDeliveredAccountId(Long deliveredAccountId) {
        this.deliveredAccountId = deliveredAccountId;
    }

    public NotificationDeliveryStatus getStatus() {
        return status;
    }

    public void setStatus(NotificationDeliveryStatus status) {
        this.status = status;
    }

    public LocalDateTime getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(LocalDateTime deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public LocalDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(LocalDateTime readAt) {
        this.readAt = readAt;
    }
}

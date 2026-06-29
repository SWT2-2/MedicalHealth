ALTER TABLE notification_delivery
    ADD COLUMN read_at DATETIME NULL;

UPDATE notification_record
SET recipient_account_id = NULL
WHERE recipient_role = 'PATIENT'
  AND primary_topic LIKE 'patient:%';

CREATE INDEX idx_notification_delivery_read
    ON notification_delivery (notification_id, topic, status);

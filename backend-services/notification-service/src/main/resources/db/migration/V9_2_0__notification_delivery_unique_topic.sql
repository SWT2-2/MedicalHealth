-- Concurrent read receipts could insert duplicate (notification_id, topic) delivery rows before
-- the uniqueness guard existed. Keep the oldest row per pair and delete the remaining duplicates
-- so the unique constraint can be applied to an existing database.
DELETE duplicate_delivery
FROM notification_delivery duplicate_delivery
JOIN notification_delivery keep_delivery
  ON duplicate_delivery.notification_id = keep_delivery.notification_id
 AND duplicate_delivery.topic = keep_delivery.topic
 AND duplicate_delivery.id > keep_delivery.id;

ALTER TABLE notification_delivery
    ADD CONSTRAINT uk_notification_delivery_notification_topic UNIQUE (notification_id, topic);

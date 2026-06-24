-- Remove preloaded notifications and delivery cursors.
DELETE FROM notification_delivery;
DELETE FROM notification_cursor;
DELETE FROM notification_record;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

-- Remove preloaded registration and queue business documents.
DELETE FROM queue_ticket;
DELETE FROM registration;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

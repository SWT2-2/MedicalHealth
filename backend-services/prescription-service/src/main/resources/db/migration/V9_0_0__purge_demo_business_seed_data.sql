-- Remove preloaded prescription business documents and review/payment read models.
DELETE FROM prescription_payment_read_model;
DELETE FROM prescription_ai_review_record;
DELETE FROM prescription_item;
DELETE FROM prescription;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

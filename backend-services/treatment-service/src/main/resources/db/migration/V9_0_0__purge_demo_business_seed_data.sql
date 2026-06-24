-- Remove preloaded treatment task and execution business documents.
DELETE FROM treatment_manual_review_record;
DELETE FROM treatment_execution_record;
DELETE FROM treatment_execution_task;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

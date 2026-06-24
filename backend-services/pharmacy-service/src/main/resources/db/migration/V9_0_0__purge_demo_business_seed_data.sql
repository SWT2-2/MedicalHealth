-- Keep pharmacy inventory, but remove preloaded dispensing and return business documents.
DELETE FROM pharmacy_return_record;
DELETE FROM dispense_item;
DELETE FROM dispense_order;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

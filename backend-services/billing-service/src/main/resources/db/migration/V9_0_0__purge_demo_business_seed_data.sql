-- Remove preloaded billing, payment, invoice, refund, and settlement documents.
DELETE FROM settlement_record;
DELETE FROM invoice_record;
DELETE FROM refund_record;
DELETE FROM payment_record;
DELETE FROM charge_item;
DELETE FROM charge_bill;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

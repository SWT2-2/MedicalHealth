-- Remove preloaded operations snapshots and audit fixtures.
DELETE FROM ops_command_audit;
DELETE FROM ops_target_health_snapshot;
DELETE FROM ops_query_audit;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

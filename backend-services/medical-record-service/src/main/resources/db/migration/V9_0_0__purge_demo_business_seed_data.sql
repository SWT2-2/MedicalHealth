-- Remove preloaded medical record drafts, confirmed records, and archive readiness documents.
DELETE FROM case_archive_readiness;
DELETE FROM case_archive;
DELETE FROM medical_record;
DELETE FROM medical_record_draft;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

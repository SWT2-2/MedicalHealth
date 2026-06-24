-- Keep patient profiles and login fixtures, but remove preloaded consultation business flows.
DELETE FROM pre_consultation_binding;
DELETE FROM triage_result;
DELETE FROM pre_consultation_message;
DELETE FROM pre_consultation_session;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

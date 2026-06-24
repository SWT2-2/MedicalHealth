-- Remove preloaded visit cases, consultations, diagnoses, AI drafts, and medical orders.
DELETE FROM medical_order;
DELETE FROM ai_suggestion_draft;
DELETE FROM diagnosis_record;
DELETE FROM initial_consultation_record;
DELETE FROM visit_case;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

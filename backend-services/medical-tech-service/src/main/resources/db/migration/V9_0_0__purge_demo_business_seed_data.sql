-- Remove preloaded examination/lab tasks and report business documents.
DELETE FROM final_result;
DELETE FROM ai_preliminary_report;
DELETE FROM medical_tech_task;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

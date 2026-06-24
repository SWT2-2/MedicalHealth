-- Keep prompt templates and knowledge base content, but remove preloaded AI business records.
DELETE FROM ai_stream_fragment;
DELETE FROM ai_stream_session;
DELETE FROM ai_interaction_record;
DELETE FROM embedding_job;
DELETE FROM outbox_delivery;
DELETE FROM outbox_event;
DELETE FROM inbox_event;
DELETE FROM idempotency_record;
DELETE FROM operation_audit;

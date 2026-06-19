ALTER TABLE idempotency_record ADD COLUMN action VARCHAR(64);
ALTER TABLE idempotency_record ADD COLUMN business_key VARCHAR(128);
ALTER TABLE idempotency_record ADD COLUMN response_snapshot TEXT;
ALTER TABLE idempotency_record ADD COLUMN expires_at DATETIME;

UPDATE idempotency_record
SET action = business_type,
    business_key = business_type,
    response_snapshot = response_body,
    expires_at = CURRENT_TIMESTAMP;

ALTER TABLE idempotency_record MODIFY COLUMN action VARCHAR(64) NOT NULL;
ALTER TABLE idempotency_record MODIFY COLUMN business_key VARCHAR(128) NOT NULL;
ALTER TABLE idempotency_record MODIFY COLUMN expires_at DATETIME NOT NULL;
ALTER TABLE idempotency_record MODIFY COLUMN business_type VARCHAR(128) NULL;
ALTER TABLE idempotency_record MODIFY COLUMN request_hash VARCHAR(64);
ALTER TABLE idempotency_record ADD CONSTRAINT uk_idempotency_record_key UNIQUE (idempotency_key);

ALTER TABLE outbox_delivery ADD COLUMN subscriber_service VARCHAR(64);
ALTER TABLE outbox_delivery ADD COLUMN handler_name VARCHAR(128);
ALTER TABLE outbox_delivery ADD COLUMN delivery_status VARCHAR(32);
ALTER TABLE outbox_delivery ADD COLUMN attempt_count INT;
ALTER TABLE outbox_delivery ADD COLUMN last_error TEXT;
ALTER TABLE outbox_delivery ADD COLUMN last_attempt_at DATETIME;
ALTER TABLE outbox_delivery ADD COLUMN delivered_at DATETIME;
ALTER TABLE outbox_delivery ADD COLUMN manual_skip BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE outbox_delivery ADD COLUMN skip_reason VARCHAR(512);
ALTER TABLE outbox_delivery ADD COLUMN archive_impact VARCHAR(32);
ALTER TABLE outbox_delivery ADD COLUMN skipped_by VARCHAR(64);
ALTER TABLE outbox_delivery ADD COLUMN skipped_at DATETIME;

UPDATE outbox_delivery
SET subscriber_service = consumer,
    handler_name = consumer,
    delivery_status = status,
    attempt_count = retry_count;

ALTER TABLE outbox_delivery MODIFY COLUMN subscriber_service VARCHAR(64) NOT NULL;
ALTER TABLE outbox_delivery MODIFY COLUMN handler_name VARCHAR(128) NOT NULL;
ALTER TABLE outbox_delivery MODIFY COLUMN delivery_status VARCHAR(32) NOT NULL;
ALTER TABLE outbox_delivery MODIFY COLUMN attempt_count INT NOT NULL;
ALTER TABLE outbox_delivery ADD CONSTRAINT uk_outbox_delivery_event_subscriber_handler UNIQUE (event_id, subscriber_service, handler_name);
CREATE INDEX idx_outbox_delivery_status ON outbox_delivery (delivery_status);
CREATE INDEX idx_outbox_delivery_next_retry_at ON outbox_delivery (delivery_status, next_retry_at);

ALTER TABLE inbox_event ADD COLUMN handler_name VARCHAR(128) NOT NULL DEFAULT 'registration.default-handler';
ALTER TABLE inbox_event ADD COLUMN source_service VARCHAR(64) NOT NULL DEFAULT 'unknown-service';
ALTER TABLE inbox_event ADD COLUMN aggregate_id VARCHAR(64) NOT NULL DEFAULT '0';
ALTER TABLE inbox_event ADD COLUMN aggregate_version INT NOT NULL DEFAULT 0;
ALTER TABLE inbox_event ADD COLUMN retry_count INT NOT NULL DEFAULT 0;
ALTER TABLE inbox_event ADD COLUMN last_error TEXT;
ALTER TABLE inbox_event ADD COLUMN processed_at DATETIME;
ALTER TABLE inbox_event ADD COLUMN trace_id VARCHAR(64);
ALTER TABLE inbox_event ADD COLUMN manual_skip BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE inbox_event ADD COLUMN skip_reason VARCHAR(512);
ALTER TABLE inbox_event ADD COLUMN archive_impact VARCHAR(32);
ALTER TABLE inbox_event ADD COLUMN skipped_by VARCHAR(64);
ALTER TABLE inbox_event ADD COLUMN skipped_at DATETIME;
ALTER TABLE inbox_event ADD CONSTRAINT uk_inbox_event_event_handler UNIQUE (event_id, handler_name);
CREATE INDEX idx_inbox_event_event_id ON inbox_event (event_id);
CREATE INDEX idx_inbox_event_status ON inbox_event (status);

ALTER TABLE operation_audit ADD COLUMN business_type VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN business_id VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN operator_role VARCHAR(32);
ALTER TABLE operation_audit ADD COLUMN trace_id VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN detail_json TEXT;
ALTER TABLE operation_audit ADD COLUMN result VARCHAR(32);

UPDATE operation_audit
SET business_type = target_type,
    business_id = target_id,
    detail_json = detail;

ALTER TABLE operation_audit MODIFY COLUMN operation_type VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN business_type VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN business_id VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN operator_id VARCHAR(64) NOT NULL;
CREATE INDEX idx_operation_audit_business ON operation_audit (business_type, business_id);
CREATE INDEX idx_operation_audit_operator ON operation_audit (operator_id);

ALTER TABLE registration ADD COLUMN compensation_status VARCHAR(32);
ALTER TABLE registration ADD COLUMN compensation_action VARCHAR(64);
ALTER TABLE registration ADD COLUMN compensation_context TEXT;
ALTER TABLE registration ADD COLUMN compensation_retry_count INT DEFAULT 0;
ALTER TABLE registration ADD COLUMN next_compensation_retry_at DATETIME;

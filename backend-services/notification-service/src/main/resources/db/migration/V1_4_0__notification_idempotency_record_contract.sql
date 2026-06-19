ALTER TABLE idempotency_record ADD COLUMN action VARCHAR(64);
ALTER TABLE idempotency_record ADD COLUMN business_key VARCHAR(128);
ALTER TABLE idempotency_record ADD COLUMN response_snapshot TEXT;
ALTER TABLE idempotency_record ADD COLUMN expires_at DATETIME;

UPDATE idempotency_record
SET action = COALESCE(action, business_type),
    business_key = COALESCE(business_key, business_type),
    response_snapshot = COALESCE(response_snapshot, response_body),
    expires_at = COALESCE(expires_at, CURRENT_TIMESTAMP);

ALTER TABLE idempotency_record MODIFY COLUMN action VARCHAR(64) NOT NULL;
ALTER TABLE idempotency_record MODIFY COLUMN business_key VARCHAR(128) NOT NULL;
ALTER TABLE idempotency_record MODIFY COLUMN expires_at DATETIME NOT NULL;

ALTER TABLE idempotency_record ADD CONSTRAINT uk_idempotency_record_key UNIQUE (idempotency_key);

ALTER TABLE operation_audit ADD COLUMN business_type VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN business_id VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN operator_role VARCHAR(32);
ALTER TABLE operation_audit ADD COLUMN trace_id VARCHAR(64);
ALTER TABLE operation_audit ADD COLUMN detail_json TEXT;
ALTER TABLE operation_audit ADD COLUMN result VARCHAR(32);

UPDATE operation_audit
SET business_type = COALESCE(target_type, 'NOTIFICATION'),
    business_id = COALESCE(target_id, CAST(id AS CHAR)),
    detail_json = detail;

ALTER TABLE operation_audit MODIFY COLUMN operation_type VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN business_type VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN business_id VARCHAR(64) NOT NULL;
ALTER TABLE operation_audit MODIFY COLUMN operator_id VARCHAR(64) NOT NULL;
CREATE INDEX idx_operation_audit_business ON operation_audit (business_type, business_id);
CREATE INDEX idx_operation_audit_operator ON operation_audit (operator_id);

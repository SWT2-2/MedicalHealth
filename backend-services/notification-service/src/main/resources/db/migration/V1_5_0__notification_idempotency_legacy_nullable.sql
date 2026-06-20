ALTER TABLE idempotency_record MODIFY COLUMN business_type VARCHAR(128) NULL;
ALTER TABLE idempotency_record MODIFY COLUMN request_hash VARCHAR(64);

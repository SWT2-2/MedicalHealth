ALTER TABLE refund_record
    ADD COLUMN refund_no VARCHAR(40);
ALTER TABLE refund_record
    ADD COLUMN payment_record_id BIGINT;
ALTER TABLE refund_record
    ADD COLUMN business_type VARCHAR(32);
ALTER TABLE refund_record
    ADD COLUMN business_id BIGINT;
ALTER TABLE refund_record
    ADD COLUMN patient_id BIGINT;
ALTER TABLE refund_record
    ADD COLUMN reason VARCHAR(512);
ALTER TABLE refund_record
    ADD COLUMN reject_reason VARCHAR(512);
ALTER TABLE refund_record
    ADD COLUMN manual_close_reason VARCHAR(512);
ALTER TABLE refund_record
    ADD COLUMN allow_archive BOOLEAN;
ALTER TABLE refund_record
    ADD COLUMN operator_id VARCHAR(64);
ALTER TABLE refund_record
    ADD COLUMN applied_at DATETIME;
ALTER TABLE refund_record
    ADD COLUMN processed_at DATETIME;
ALTER TABLE refund_record
    ADD COLUMN closed_at DATETIME;

UPDATE refund_record r
SET refund_no = CONCAT('RFLEGACY', r.id),
    business_type = 'REGISTRATION',
    business_id = r.charge_bill_id,
    patient_id = 0,
    applied_at = CURRENT_TIMESTAMP
WHERE refund_no IS NULL;

ALTER TABLE refund_record MODIFY COLUMN refund_no VARCHAR(40) NOT NULL;
ALTER TABLE refund_record MODIFY COLUMN business_type VARCHAR(32) NOT NULL;
ALTER TABLE refund_record MODIFY COLUMN business_id BIGINT NOT NULL;
ALTER TABLE refund_record MODIFY COLUMN patient_id BIGINT NOT NULL;

CREATE UNIQUE INDEX uk_refund_no ON refund_record (refund_no);
CREATE INDEX idx_refund_bill_status ON refund_record (charge_bill_id, status);
CREATE INDEX idx_refund_processed ON refund_record (status, processed_at);

ALTER TABLE invoice_record
    ADD COLUMN issued_at DATETIME;
ALTER TABLE invoice_record
    ADD COLUMN printed_count INT NOT NULL DEFAULT 0;
ALTER TABLE invoice_record
    ADD COLUMN last_printed_at DATETIME;

CREATE UNIQUE INDEX uk_invoice_no ON invoice_record (invoice_no);
CREATE INDEX idx_invoice_bill_status ON invoice_record (charge_bill_id, status);

ALTER TABLE settlement_record
    ADD COLUMN payment_count INT NOT NULL DEFAULT 0;
ALTER TABLE settlement_record
    ADD COLUMN refund_count INT NOT NULL DEFAULT 0;
ALTER TABLE settlement_record
    ADD COLUMN invoice_count INT NOT NULL DEFAULT 0;
ALTER TABLE settlement_record
    ADD COLUMN confirmed_at DATETIME;
ALTER TABLE settlement_record
    ADD COLUMN confirmed_by VARCHAR(64);

CREATE UNIQUE INDEX uk_settlement_date ON settlement_record (settlement_date);

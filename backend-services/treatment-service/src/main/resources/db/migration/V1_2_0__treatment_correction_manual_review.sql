ALTER TABLE treatment_execution_task
    MODIFY COLUMN status VARCHAR(32) NOT NULL;

ALTER TABLE treatment_execution_record
    ADD COLUMN record_status VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED';

ALTER TABLE treatment_execution_record
    ADD COLUMN corrected_by_record_id BIGINT;

ALTER TABLE treatment_execution_record
    ADD COLUMN correction_reason VARCHAR(512);

CREATE TABLE treatment_manual_review_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    resolution VARCHAR(64) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    financial_reference VARCHAR(128),
    allow_archive BOOLEAN NOT NULL,
    resolved_by_staff_id BIGINT,
    resolved_at DATETIME NOT NULL,
    created_at DATETIME,
    updated_at DATETIME,
    created_by VARCHAR(64),
    updated_by VARCHAR(64),
    version BIGINT,
    INDEX idx_treatment_manual_review_task (task_id)
);

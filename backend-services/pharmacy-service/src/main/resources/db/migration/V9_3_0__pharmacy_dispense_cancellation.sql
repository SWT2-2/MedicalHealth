CREATE TABLE prescription_dispense_cancellation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    prescription_id BIGINT NOT NULL,
    reason VARCHAR(512),
    created_at DATETIME,
    updated_at DATETIME,
    created_by VARCHAR(64),
    updated_by VARCHAR(64),
    version BIGINT,
    CONSTRAINT uk_dispense_cancellation_prescription UNIQUE (prescription_id)
);

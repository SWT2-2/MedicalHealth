ALTER TABLE prescription_dispense_cancellation
    ADD COLUMN state VARCHAR(32) NOT NULL DEFAULT 'LOCKED';

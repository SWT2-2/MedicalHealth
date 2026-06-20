ALTER TABLE medical_record
    ADD COLUMN patient_name VARCHAR(64) NULL;

CREATE INDEX idx_medical_record_patient_name
    ON medical_record (patient_name);

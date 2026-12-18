ALTER TABLE medical_record_draft
    MODIFY COLUMN chief_complaint VARCHAR(2000);

ALTER TABLE medical_record
    MODIFY COLUMN chief_complaint VARCHAR(2000);

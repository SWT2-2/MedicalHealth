ALTER TABLE medical_tech_task
    ADD COLUMN doctor_staff_id BIGINT,
    ADD COLUMN doctor_profile_id BIGINT,
    ADD COLUMN department_id BIGINT,
    ADD COLUMN department_name VARCHAR(128);

CREATE INDEX idx_medical_tech_visit_doctor ON medical_tech_task (visit_case_id, doctor_staff_id);

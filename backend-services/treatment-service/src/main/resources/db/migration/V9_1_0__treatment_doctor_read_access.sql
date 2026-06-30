ALTER TABLE treatment_execution_task
    ADD COLUMN doctor_staff_id BIGINT;

CREATE INDEX idx_treatment_visit_doctor
    ON treatment_execution_task (visit_case_id, doctor_staff_id);

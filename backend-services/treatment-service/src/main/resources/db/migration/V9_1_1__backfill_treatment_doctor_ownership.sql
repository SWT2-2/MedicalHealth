UPDATE treatment_execution_task
SET doctor_staff_id = CASE visit_case_id
    WHEN 80002 THEN 102
    WHEN 80005 THEN 104
    WHEN 80106 THEN 124
    WHEN 80109 THEN 125
    ELSE doctor_staff_id
END
WHERE doctor_staff_id IS NULL
  AND visit_case_id IN (80002, 80005, 80106, 80109);

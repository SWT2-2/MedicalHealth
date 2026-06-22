INSERT INTO treatment_execution_task (
    id, task_no, task_type, status, medical_order_id, visit_case_id, registration_id, patient_id,
    charge_bill_id, payment_record_id, item_id, item_name, accepted_at, accepted_by_staff_id,
    started_at, started_by_staff_id, completed_at, completed_by_staff_id, execution_summary,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_no, 'TREATMENT', seed.status, seed.medical_order_id, seed.visit_case_id, seed.registration_id,
       seed.patient_id, seed.charge_bill_id, seed.payment_record_id, seed.item_id, seed.item_name,
       CASE WHEN seed.status IN ('ACCEPTED', 'IN_PROGRESS', 'COMPLETED') THEN NOW() - INTERVAL 80 MINUTE ELSE NULL END,
       501,
       CASE WHEN seed.status IN ('IN_PROGRESS', 'COMPLETED') THEN NOW() - INTERVAL 60 MINUTE ELSE NULL END,
       501,
       CASE WHEN seed.status = 'COMPLETED' THEN NOW() - INTERVAL 30 MINUTE ELSE NULL END,
       CASE WHEN seed.status = 'COMPLETED' THEN 501 ELSE NULL END,
       seed.execution_summary, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'TR202606220001' AS task_no, 'COMPLETED' AS status, 84005 AS medical_order_id, 80005 AS visit_case_id, 1006 AS registration_id, 1006 AS patient_id, 9105 AS charge_bill_id, 9315 AS payment_record_id, 2201 AS item_id, '雾化吸入' AS item_name, '雾化吸入已完成，患儿无不适。' AS execution_summary
    UNION ALL SELECT 1002, 'TR202606220002', 'CREATED', 84007, 80002, 1002, 1002, 9106, 9316, 2204, '门诊护理观察', '已缴费，待执行生命体征观察。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM treatment_execution_task existing WHERE existing.id = seed.id OR existing.task_no = seed.task_no);

INSERT INTO treatment_execution_record (
    id, task_id, execution_content, materials_used, operator_staff_id, recorded_at, record_status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 1101, 1001, '按医嘱完成雾化吸入 15 分钟，执行前后核对患儿姓名和药液。', '雾化面罩 1 个，生理盐水 1 支',
       501, NOW() - INTERVAL 28 MINUTE, 'CONFIRMED', NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM treatment_execution_record WHERE id = 1101);

INSERT INTO treatment_manual_review_record (
    id, task_id, resolution, reason, financial_reference, allow_archive, resolved_by_staff_id, resolved_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 1201, 1001, 'ARCHIVE_ALLOWED', '处置已完成且无退费争议，可进入病案归档。', 'BILL202606220105',
       TRUE, 501, NOW() - INTERVAL 20 MINUTE, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM treatment_manual_review_record WHERE id = 1201);

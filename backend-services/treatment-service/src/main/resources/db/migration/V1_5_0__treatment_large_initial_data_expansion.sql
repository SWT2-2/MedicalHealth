INSERT INTO treatment_execution_task (
    id, task_no, task_type, status, medical_order_id, visit_case_id, registration_id, patient_id,
    charge_bill_id, payment_record_id, item_id, item_name, accepted_at, accepted_by_staff_id,
    started_at, started_by_staff_id, completed_at, completed_by_staff_id, execution_summary,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_no, 'TREATMENT', seed.status, seed.medical_order_id, seed.visit_case_id, seed.registration_id,
       seed.patient_id, seed.charge_bill_id, seed.payment_record_id, seed.item_id, seed.item_name,
       seed.accepted_at, seed.accepted_by_staff_id, seed.started_at, seed.started_by_staff_id,
       seed.completed_at, seed.completed_by_staff_id, seed.execution_summary, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'TR202606230011' AS task_no, 'COMPLETED' AS status, 84110 AS medical_order_id, 80106 AS visit_case_id, 1016 AS registration_id, 1016 AS patient_id, 9120 AS charge_bill_id, 9350 AS payment_record_id, 2204 AS item_id, '门诊护理观察' AS item_name, '2026-06-23 11:18:00' AS accepted_at, 501 AS accepted_by_staff_id, '2026-06-23 11:25:00' AS started_at, 501 AS started_by_staff_id, '2026-06-23 11:55:00' AS completed_at, 501 AS completed_by_staff_id, '完成体温、精神状态和补液观察，患儿无明显脱水。' AS execution_summary
    UNION ALL SELECT 1012, 'TR202606230012', 'IN_PROGRESS', 84113, 80109, 1019, 1019, 9123, 9353, 2308, '小创面清创', '2026-06-24 14:55:00', 521, '2026-06-24 15:05:00', 521, NULL, NULL, '已完成身份核对和创面评估，正在清创换药。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM treatment_execution_task existing WHERE existing.id = seed.id OR existing.task_no = seed.task_no);

INSERT INTO treatment_execution_record (
    id, task_id, execution_content, materials_used, operator_staff_id, recorded_at, record_status,
    corrected_by_record_id, correction_reason, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.execution_content, seed.materials_used, seed.operator_staff_id,
       seed.recorded_at, seed.record_status, seed.corrected_by_record_id, seed.correction_reason,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1111 AS id, 1011 AS task_id, '观察 30 分钟，体温 37.8 摄氏度，精神尚可，饮水可。' AS execution_content, '体温计 1 支，观察记录单 1 份' AS materials_used, 501 AS operator_staff_id, '2026-06-23 11:57:00' AS recorded_at, 'CONFIRMED' AS record_status, NULL AS corrected_by_record_id, NULL AS correction_reason
    UNION ALL SELECT 1112, 1012, '创面以碘伏消毒后清创，覆盖无菌敷料。', '碘伏 10ml，无菌纱布 2 块，绷带 1 卷', 521, '2026-06-24 15:18:00', 'CONFIRMED', NULL, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM treatment_execution_record existing WHERE existing.id = seed.id);

INSERT INTO treatment_manual_review_record (
    id, task_id, resolution, reason, financial_reference, allow_archive, resolved_by_staff_id, resolved_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.resolution, seed.reason, seed.financial_reference, seed.allow_archive,
       seed.resolved_by_staff_id, seed.resolved_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1211 AS id, 1011 AS task_id, 'ARCHIVE_ALLOWED' AS resolution, '处置已完成且无费用争议，可进入归档。' AS reason, 'BILL202606230120' AS financial_reference, TRUE AS allow_archive, 501 AS resolved_by_staff_id, '2026-06-23 12:05:00' AS resolved_at
    UNION ALL SELECT 1212, 1012, 'PARTIAL_REFUND_NOTED', '实际耗材少于预估，已产生部分退费记录，归档需等待退费事实同步。', 'RF202606230012', FALSE, 521, '2026-06-24 15:20:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM treatment_manual_review_record existing WHERE existing.id = seed.id);

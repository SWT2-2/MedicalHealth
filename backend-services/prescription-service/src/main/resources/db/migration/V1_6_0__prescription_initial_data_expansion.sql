INSERT INTO prescription (
    id, prescription_no, status, medical_order_id, visit_case_id, registration_id, patient_id, doctor_staff_id,
    department_id, diagnosis_summary, template_id, total_amount, confirmed_ai_review_id, charge_bill_id,
    confirmed_at, paid_at, manual_override_reason, approval_reference, compensation_status, compensation_retry_count,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_no, seed.status, seed.medical_order_id, seed.visit_case_id, seed.registration_id,
       seed.patient_id, seed.doctor_staff_id, seed.department_id, seed.diagnosis_summary, seed.template_id,
       seed.total_amount, seed.confirmed_ai_review_id, seed.charge_bill_id, seed.confirmed_at, seed.paid_at,
       seed.manual_override_reason, seed.approval_reference, 'NONE', 0, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 85001 AS id, 'RX202606220001' AS prescription_no, 'PAID' AS status, 84006 AS medical_order_id, 80004 AS visit_case_id, 1005 AS registration_id, 1005 AS patient_id, 106 AS doctor_staff_id, 106 AS department_id, '慢性鼻炎急性加重' AS diagnosis_summary, 3006 AS template_id, 78.50 AS total_amount, 86001 AS confirmed_ai_review_id, 9201 AS charge_bill_id, NOW() - INTERVAL 80 MINUTE AS confirmed_at, NOW() - INTERVAL 75 MINUTE AS paid_at, NULL AS manual_override_reason, NULL AS approval_reference
    UNION ALL SELECT 85002, 'RX202606220002', 'CONFIRMED', NULL, 80003, 1003, 1003, 103, 103, '胃食管反流病', 3003, 47.50, 86002, 9202, NOW() - INTERVAL 25 MINUTE, NULL, NULL, NULL
    UNION ALL SELECT 85003, 'RX202606220003', 'DRAFT', NULL, 80002, 1002, 1002, 102, 102, '胸痛待查，高血压病史', 3002, 42.50, NULL, NULL, NULL, NULL, NULL, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription existing WHERE existing.id = seed.id OR existing.prescription_no = seed.prescription_no);

INSERT INTO prescription_item (
    id, prescription_id, drug_id, drug_name, dosage, usage_method, frequency, duration_days, quantity,
    unit_price, amount, remarks, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_id, seed.drug_id, seed.drug_name, seed.dosage, seed.usage_method,
       seed.frequency, seed.duration_days, seed.quantity, seed.unit_price, seed.amount, seed.remarks,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 85101 AS id, 85001 AS prescription_id, 1011 AS drug_id, '布地奈德鼻喷雾剂' AS drug_name, '每侧鼻孔1喷' AS dosage, '鼻喷' AS usage_method, '每日一次' AS frequency, 7 AS duration_days, 1 AS quantity, 62.00 AS unit_price, 62.00 AS amount, '用药后复诊评估'
    UNION ALL SELECT 85102, 85001, 1012, '西地碘含片', '1片', '含服', '每日三次', 5, 1, 16.50, 16.50, '咽痛明显时使用'
    UNION ALL SELECT 85103, 85002, 1006, '奥美拉唑肠溶胶囊', '20mg', '口服', '每日一次', 14, 1, 29.50, 29.50, '早餐前服用'
    UNION ALL SELECT 85104, 85002, 1007, '蒙脱石散', '1袋', '口服', '每日三次', 3, 1, 18.00, 18.00, '腹泻时短期使用'
    UNION ALL SELECT 85105, 85003, 1004, '苯磺酸氨氯地平片', '5mg', '口服', '每日一次', 14, 1, 24.60, 24.60, '监测血压'
    UNION ALL SELECT 85106, 85003, 1005, '酒石酸美托洛尔片', '12.5mg', '口服', '每日两次', 14, 1, 17.90, 17.90, '医生确认心率后使用'
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_item existing WHERE existing.id = seed.id);

INSERT INTO prescription_ai_review_record (
    id, prescription_id, prescription_version, review_status, risk_level, medication_suggestions,
    interaction_warnings, raw_result, reviewed_at, bound_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_id, 0, seed.review_status, seed.risk_level, seed.medication_suggestions,
       seed.interaction_warnings, seed.raw_result, seed.reviewed_at, seed.bound_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 86001 AS id, 85001 AS prescription_id, 'CONFIRMED_BOUND' AS review_status, 'LOW' AS risk_level, '鼻喷激素和含片用药风险较低，需告知正确鼻喷方法。' AS medication_suggestions, '未发现明确相互作用。' AS interaction_warnings, '{"aiRecordNo":"AIR-SEED-RX-85001","mode":"SPRING_AI","riskLevel":"LOW"}' AS raw_result, NOW() - INTERVAL 82 MINUTE AS reviewed_at, NOW() - INTERVAL 80 MINUTE AS bound_at
    UNION ALL SELECT 86002, 85002, 'CONFIRMED_BOUND', 'LOW', '抑酸治疗建议短期复诊评估，关注腹泻和脱水风险。', '未发现明确相互作用。', '{"aiRecordNo":"AIR-SEED-RX-85002","mode":"SPRING_AI","riskLevel":"LOW"}', NOW() - INTERVAL 27 MINUTE, NOW() - INTERVAL 25 MINUTE
    UNION ALL SELECT 86003, 85003, 'READY_FOR_CONFIRM', 'MEDIUM', '降压药需结合心率和胸痛评估结果确认。', 'β受体阻滞剂需关注心率过缓风险。', '{"aiRecordNo":"AIR-SEED-RX-85003","mode":"SPRING_AI","riskLevel":"MEDIUM"}', NOW() - INTERVAL 10 MINUTE, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_ai_review_record existing WHERE existing.id = seed.id);

INSERT INTO prescription_payment_read_model (
    id, prescription_id, charge_bill_id, payment_record_id, payment_status, paid_amount, paid_at,
    refund_status, refunded_amount, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_id, seed.charge_bill_id, seed.payment_record_id, seed.payment_status,
       seed.paid_amount, seed.paid_at, 'NONE', 0.00, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 87001 AS id, 85001 AS prescription_id, 9201 AS charge_bill_id, 9321 AS payment_record_id, 'PAID' AS payment_status, 78.50 AS paid_amount, NOW() - INTERVAL 75 MINUTE AS paid_at
    UNION ALL SELECT 87002, 85002, 9202, NULL, 'UNPAID', 0.00, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_payment_read_model existing WHERE existing.id = seed.id OR existing.prescription_id = seed.prescription_id);


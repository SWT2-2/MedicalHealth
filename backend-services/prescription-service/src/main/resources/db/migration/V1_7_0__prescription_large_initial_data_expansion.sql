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
    SELECT 85113 AS id, 'RX202606230013' AS prescription_no, 'CONFIRMED' AS status, 84115 AS medical_order_id, 80103 AS visit_case_id, 1013 AS registration_id, 1013 AS patient_id, 123 AS doctor_staff_id, 103 AS department_id, '胃食管反流病' AS diagnosis_summary, 3013 AS template_id, 55.30 AS total_amount, 86113 AS confirmed_ai_review_id, 9213 AS charge_bill_id, '2026-06-23 10:10:00' AS confirmed_at, NULL AS paid_at, NULL AS manual_override_reason, NULL AS approval_reference
    UNION ALL SELECT 85114, 'RX202606230014', 'PAID', 84105, 80104, 1014, 1014, 125, 105, '湿疹样皮炎', 3015, 43.00, 86114, 9214, '2026-06-23 10:42:00', '2026-06-23 10:50:00', NULL, NULL
    UNION ALL SELECT 85115, 'RX202606230015', 'PAID', 84107, 80105, 1015, 1015, 126, 106, '急性鼻窦炎', 3016, 110.00, 86115, 9215, '2026-06-23 11:00:00', '2026-06-23 11:05:00', NULL, NULL
    UNION ALL SELECT 85116, 'RX202606230016', 'PAID', 84114, 80106, 1016, 1016, 124, 104, '急性胃肠炎', 3014, 48.50, 86116, 9216, '2026-06-23 11:22:00', '2026-06-23 11:25:00', NULL, NULL
    UNION ALL SELECT 85118, 'RX202606230018', 'PAID', 84112, 80108, 1018, 1018, 122, 102, '原发性高血压', 3012, 51.20, 86118, 9218, '2026-06-24 14:45:00', '2026-06-24 14:48:00', '血压偏高且患者既往用药明确，医生确认继续用药并记录复诊要求。', 'CARD-BP-20260624-001'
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
    SELECT 85301 AS id, 85113 AS prescription_id, 1025 AS drug_id, '铝碳酸镁咀嚼片' AS drug_name, '1片' AS dosage, '咀嚼' AS usage_method, '每日三次' AS frequency, 7 AS duration_days, 1 AS quantity, 25.80 AS unit_price, 25.80 AS amount, '饭后服用' AS remarks
    UNION ALL SELECT 85302, 85113, 1006, '奥美拉唑肠溶胶囊', '20mg', '口服', '每日一次', 7, 1, 29.50, 29.50, '早餐前服用'
    UNION ALL SELECT 85303, 85114, 1029, '糠酸莫米松乳膏', '薄涂', '外用', '每日一次', 5, 1, 18.00, 18.00, '避免大面积长期使用'
    UNION ALL SELECT 85304, 85114, 1009, '氯雷他定片', '10mg', '口服', '每晚一次', 5, 1, 25.00, 25.00, '嗜睡时避免驾驶'
    UNION ALL SELECT 85305, 85115, 1031, '桉柠蒎肠溶软胶囊', '0.3g', '口服', '每日三次', 7, 1, 48.00, 48.00, '饭前半小时凉开水送服'
    UNION ALL SELECT 85306, 85115, 1011, '布地奈德鼻喷雾剂', '每侧鼻孔1喷', '鼻喷', '每日一次', 7, 1, 62.00, 62.00, '说明鼻喷方法'
    UNION ALL SELECT 85307, 85116, 1028, '枯草杆菌二联活菌颗粒', '1袋', '冲服', '每日两次', 5, 1, 33.50, 33.50, '温水冲服'
    UNION ALL SELECT 85308, 85116, 1015, '口服补液盐III', '1袋', '口服', '少量多次', 2, 1, 15.00, 15.00, '按说明兑水'
    UNION ALL SELECT 85309, 85118, 1023, '缬沙坦胶囊', '80mg', '口服', '每日一次', 14, 1, 36.20, 36.20, '每日固定时间服用'
    UNION ALL SELECT 85310, 85118, 1024, '硝酸甘油片', '0.5mg', '舌下含服', '必要时', 1, 1, 15.00, 15.00, '胸痛时遵医嘱使用'
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_item existing WHERE existing.id = seed.id);

INSERT INTO prescription_ai_review_record (
    id, prescription_id, prescription_version, review_status, risk_level, medication_suggestions,
    interaction_warnings, raw_result, reviewed_at, bound_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_id, 0, seed.review_status, seed.risk_level, seed.medication_suggestions,
       seed.interaction_warnings, seed.raw_result, seed.reviewed_at, seed.bound_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 86113 AS id, 85113 AS prescription_id, 'CONFIRMED_BOUND' AS review_status, 'LOW' AS risk_level, '抑酸和胃黏膜保护治疗风险较低，建议短期复诊评估。' AS medication_suggestions, '未发现明确相互作用。' AS interaction_warnings, '{"aiRecordNo":"AIR-SEED-RX-85113","mode":"SPRING_AI","riskLevel":"LOW"}' AS raw_result, '2026-06-23 10:08:00' AS reviewed_at, '2026-06-23 10:10:00' AS bound_at
    UNION ALL SELECT 86114, 85114, 'CONFIRMED_BOUND', 'LOW', '外用激素需控制面积和疗程，口服抗组胺注意嗜睡。', '未发现明确相互作用。', '{"aiRecordNo":"AIR-SEED-RX-85114","mode":"SPRING_AI","riskLevel":"LOW"}', '2026-06-23 10:40:00', '2026-06-23 10:42:00'
    UNION ALL SELECT 86115, 85115, 'CONFIRMED_BOUND', 'LOW', '鼻喷激素和黏液促排药风险较低，需告知正确使用方式。', '未发现明确相互作用。', '{"aiRecordNo":"AIR-SEED-RX-85115","mode":"SPRING_AI","riskLevel":"LOW"}', '2026-06-23 10:58:00', '2026-06-23 11:00:00'
    UNION ALL SELECT 86116, 85116, 'CONFIRMED_BOUND', 'LOW', '儿童腹泻重点补液和观察尿量，益生菌与热水错开。', '未发现明确相互作用。', '{"aiRecordNo":"AIR-SEED-RX-85116","mode":"SPRING_AI","riskLevel":"LOW"}', '2026-06-23 11:20:00', '2026-06-23 11:22:00'
    UNION ALL SELECT 86118, 85118, 'CONFIRMED_BOUND', 'MEDIUM', '降压药需规律复诊，硝酸甘油仅按胸痛医嘱使用。', '硝酸甘油与部分降压药同用可能增加低血压风险。', '{"aiRecordNo":"AIR-SEED-RX-85118","mode":"SPRING_AI","riskLevel":"MEDIUM","manualOverride":true}', '2026-06-24 14:43:00', '2026-06-24 14:45:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM prescription_ai_review_record existing WHERE existing.id = seed.id);

INSERT INTO prescription_payment_read_model (
    id, prescription_id, charge_bill_id, payment_record_id, payment_status, paid_amount, paid_at,
    refund_status, refunded_amount, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.prescription_id, seed.charge_bill_id, seed.payment_record_id, seed.payment_status,
       seed.paid_amount, seed.paid_at, seed.refund_status, seed.refunded_amount, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 87113 AS id, 85113 AS prescription_id, 9213 AS charge_bill_id, NULL AS payment_record_id, 'UNPAID' AS payment_status, 0.00 AS paid_amount, NULL AS paid_at, 'NONE' AS refund_status, 0.00 AS refunded_amount
    UNION ALL SELECT 87114, 85114, 9214, 9364, 'PAID', 43.00, '2026-06-23 10:50:00', 'NONE', 0.00
    UNION ALL SELECT 87115, 85115, 9215, 9365, 'PAID', 110.00, '2026-06-23 11:05:00', 'NONE', 0.00
    UNION ALL SELECT 87116, 85116, 9216, 9366, 'PAID', 48.50, '2026-06-23 11:25:00', 'NONE', 0.00
    UNION ALL SELECT 87118, 85118, 9218, 9368, 'PAID', 51.20, '2026-06-24 14:48:00', 'NONE', 0.00
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM prescription_payment_read_model existing
    WHERE existing.id = seed.id OR existing.prescription_id = seed.prescription_id
);

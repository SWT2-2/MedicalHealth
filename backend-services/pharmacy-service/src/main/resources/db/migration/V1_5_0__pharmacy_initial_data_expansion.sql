INSERT INTO pharmacy_inventory_item (
    id, drug_id, drug_name, stock_quantity, locked_quantity, unit, auto_dispense_enabled, status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.drug_id, seed.drug_name, seed.stock_quantity, seed.locked_quantity, seed.unit,
       seed.auto_dispense_enabled, 'ACTIVE', NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 1001 AS drug_id, '盐酸氨溴索口服液' AS drug_name, 180 AS stock_quantity, 6 AS locked_quantity, '瓶' AS unit, TRUE AS auto_dispense_enabled
    UNION ALL SELECT 1002, 1002, '孟鲁司特钠片', 120, 4, '盒', TRUE
    UNION ALL SELECT 1003, 1003, '沙丁胺醇气雾剂', 75, 2, '支', FALSE
    UNION ALL SELECT 1004, 1004, '苯磺酸氨氯地平片', 260, 8, '盒', TRUE
    UNION ALL SELECT 1005, 1005, '酒石酸美托洛尔片', 220, 5, '盒', TRUE
    UNION ALL SELECT 1006, 1006, '奥美拉唑肠溶胶囊', 190, 3, '盒', TRUE
    UNION ALL SELECT 1007, 1007, '蒙脱石散', 160, 2, '盒', TRUE
    UNION ALL SELECT 1008, 1008, '对乙酰氨基酚混悬滴剂', 95, 3, '瓶', TRUE
    UNION ALL SELECT 1009, 1009, '氯雷他定片', 210, 6, '盒', TRUE
    UNION ALL SELECT 1010, 1010, '炉甘石洗剂', 140, 1, '瓶', TRUE
    UNION ALL SELECT 1011, 1011, '布地奈德鼻喷雾剂', 130, 4, '支', TRUE
    UNION ALL SELECT 1012, 1012, '西地碘含片', 170, 5, '盒', TRUE
) seed
WHERE NOT EXISTS (SELECT 1 FROM pharmacy_inventory_item existing WHERE existing.id = seed.id OR existing.drug_id = seed.drug_id);

INSERT INTO dispense_order (
    id, dispense_no, status, prescription_id, prescription_no, medical_order_id, visit_case_id, registration_id,
    patient_id, doctor_staff_id, department_id, charge_bill_id, payment_record_id, paid_amount, paid_at,
    prepared_by_staff_id, prepared_at, dispensed_by_staff_id, dispensed_at, remarks, return_status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.dispense_no, seed.status, seed.prescription_id, seed.prescription_no, seed.medical_order_id,
       seed.visit_case_id, seed.registration_id, seed.patient_id, seed.doctor_staff_id, seed.department_id,
       seed.charge_bill_id, seed.payment_record_id, seed.paid_amount, seed.paid_at,
       CASE WHEN seed.status IN ('PREPARED', 'DISPENSED') THEN 301 ELSE NULL END,
       CASE WHEN seed.status IN ('PREPARED', 'DISPENSED') THEN NOW() - INTERVAL 60 MINUTE ELSE NULL END,
       CASE WHEN seed.status = 'DISPENSED' THEN 301 ELSE NULL END,
       CASE WHEN seed.status = 'DISPENSED' THEN NOW() - INTERVAL 45 MINUTE ELSE NULL END,
       seed.remarks, seed.return_status, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 88001 AS id, 'DP202606220001' AS dispense_no, 'DISPENSED' AS status, 85001 AS prescription_id, 'RX202606220001' AS prescription_no, 84006 AS medical_order_id, 80004 AS visit_case_id, 1005 AS registration_id, 1005 AS patient_id, 106 AS doctor_staff_id, 106 AS department_id, 9201 AS charge_bill_id, 9321 AS payment_record_id, 78.50 AS paid_amount, NOW() - INTERVAL 75 MINUTE AS paid_at, '已核对患者身份并完成用药交代。' AS remarks, 'NONE' AS return_status
    UNION ALL SELECT 88002, 'DP202606220002', 'WAITING', 85002, 'RX202606220002', NULL, 80003, 1003, 1003, 103, 103, 9202, NULL, 0.00, NULL, '待患者完成处方缴费后发药。', 'NONE'
) seed
WHERE NOT EXISTS (SELECT 1 FROM dispense_order existing WHERE existing.id = seed.id OR existing.dispense_no = seed.dispense_no);

INSERT INTO dispense_item (
    id, dispense_order_id, drug_id, drug_name, dosage, usage_method, frequency, duration_days, quantity,
    unit_price, amount, remarks, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.dispense_order_id, seed.drug_id, seed.drug_name, seed.dosage, seed.usage_method,
       seed.frequency, seed.duration_days, seed.quantity, seed.unit_price, seed.amount, seed.remarks,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 88101 AS id, 88001 AS dispense_order_id, 1011 AS drug_id, '布地奈德鼻喷雾剂' AS drug_name, '每侧鼻孔1喷' AS dosage, '鼻喷' AS usage_method, '每日一次' AS frequency, 7 AS duration_days, 1 AS quantity, 62.00 AS unit_price, 62.00 AS amount, '药师说明鼻喷方法'
    UNION ALL SELECT 88102, 88001, 1012, '西地碘含片', '1片', '含服', '每日三次', 5, 1, 16.50, 16.50, '含服后半小时内避免饮水'
    UNION ALL SELECT 88103, 88002, 1006, '奥美拉唑肠溶胶囊', '20mg', '口服', '每日一次', 14, 1, 29.50, 29.50, '早餐前服用'
    UNION ALL SELECT 88104, 88002, 1007, '蒙脱石散', '1袋', '口服', '每日三次', 3, 1, 18.00, 18.00, '与其他药物间隔服用'
) seed
WHERE NOT EXISTS (SELECT 1 FROM dispense_item existing WHERE existing.id = seed.id);

INSERT INTO pharmacy_return_record (
    id, return_no, dispense_order_id, prescription_id, patient_id, charge_bill_id, payment_record_id,
    refund_record_id, reason, status, requested_by_staff_id, requested_at, completed_by_staff_id, completed_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 89001, 'PR202606220001', 88001, 85001, 1005, 9201, 9321, NULL,
       '患者咨询后保留用药，本记录用于药房退药申请队列联调', 'MANUAL_CLOSED', 301,
       NOW() - INTERVAL 35 MINUTE, 301, NOW() - INTERVAL 30 MINUTE, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM pharmacy_return_record WHERE id = 89001 OR return_no = 'PR202606220001');

INSERT INTO pharmacy_inventory_item (
    id, drug_id, drug_name, stock_quantity, locked_quantity, unit, auto_dispense_enabled, status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.drug_id, seed.drug_name, seed.stock_quantity, seed.locked_quantity, seed.unit,
       seed.auto_dispense_enabled, 'ACTIVE', NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1021 AS id, 1021 AS drug_id, '复方甲氧那明胶囊' AS drug_name, 96 AS stock_quantity, 2 AS locked_quantity, '瓶' AS unit, TRUE AS auto_dispense_enabled
    UNION ALL SELECT 1022, 1022, '乙酰半胱氨酸颗粒', 130, 4, '盒', TRUE
    UNION ALL SELECT 1023, 1023, '缬沙坦胶囊', 210, 3, '盒', TRUE
    UNION ALL SELECT 1024, 1024, '硝酸甘油片', 65, 1, '瓶', FALSE
    UNION ALL SELECT 1025, 1025, '铝碳酸镁咀嚼片', 180, 2, '盒', TRUE
    UNION ALL SELECT 1026, 1026, '双歧杆菌三联活菌胶囊', 120, 2, '盒', TRUE
    UNION ALL SELECT 1027, 1027, '小儿豉翘清热颗粒', 90, 2, '盒', TRUE
    UNION ALL SELECT 1028, 1028, '枯草杆菌二联活菌颗粒', 140, 3, '盒', TRUE
    UNION ALL SELECT 1029, 1029, '糠酸莫米松乳膏', 160, 1, '支', TRUE
    UNION ALL SELECT 1030, 1030, '夫西地酸乳膏', 100, 1, '支', TRUE
    UNION ALL SELECT 1031, 1031, '桉柠蒎肠溶软胶囊', 110, 2, '盒', TRUE
    UNION ALL SELECT 1032, 1032, '莫匹罗星软膏', 95, 1, '支', TRUE
    UNION ALL SELECT 1033, 1033, '左氧氟沙星片', 80, 0, '盒', FALSE
    UNION ALL SELECT 1034, 1034, '氯化钠注射液', 260, 8, '瓶', FALSE
    UNION ALL SELECT 1035, 1035, '碘伏消毒液', 120, 4, '瓶', FALSE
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
       seed.charge_bill_id, seed.payment_record_id, seed.paid_amount, seed.paid_at, seed.prepared_by_staff_id,
       seed.prepared_at, seed.dispensed_by_staff_id, seed.dispensed_at, seed.remarks, seed.return_status,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 88213 AS id, 'DP202606230013' AS dispense_no, 'WAITING' AS status, 85113 AS prescription_id, 'RX202606230013' AS prescription_no, 84115 AS medical_order_id, 80103 AS visit_case_id, 1013 AS registration_id, 1013 AS patient_id, 123 AS doctor_staff_id, 103 AS department_id, 9213 AS charge_bill_id, NULL AS payment_record_id, 0.00 AS paid_amount, NULL AS paid_at, NULL AS prepared_by_staff_id, NULL AS prepared_at, NULL AS dispensed_by_staff_id, NULL AS dispensed_at, '待患者完成缴费后发药。' AS remarks, 'NONE' AS return_status
    UNION ALL SELECT 88214, 'DP202606230014', 'PREPARED', 85114, 'RX202606230014', 84105, 80104, 1014, 1014, 125, 105, 9214, 9364, 43.00, '2026-06-23 10:50:00', 321, '2026-06-23 10:58:00', NULL, NULL, '药品已备好，待患者取药。', 'NONE'
    UNION ALL SELECT 88215, 'DP202606230015', 'DISPENSED', 85115, 'RX202606230015', 84107, 80105, 1015, 1015, 126, 106, 9215, 9365, 110.00, '2026-06-23 11:05:00', 301, '2026-06-23 11:10:00', 301, '2026-06-23 11:18:00', '已完成鼻喷剂使用方法交代。', 'NONE'
    UNION ALL SELECT 88216, 'DP202606230016', 'DISPENSED', 85116, 'RX202606230016', 84114, 80106, 1016, 1016, 124, 104, 9216, 9366, 48.50, '2026-06-23 11:25:00', 321, '2026-06-23 11:30:00', 321, '2026-06-23 11:36:00', '已向家属说明补液盐配制方法。', 'NONE'
    UNION ALL SELECT 88218, 'DP202606230018', 'PREPARED', 85118, 'RX202606230018', 84112, 80108, 1018, 1018, 122, 102, 9218, 9368, 51.20, '2026-06-24 14:48:00', 321, '2026-06-24 14:55:00', NULL, NULL, '含急救备用药，需药师当面交代。', 'NONE'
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
    SELECT 88301 AS id, 88213 AS dispense_order_id, 1025 AS drug_id, '铝碳酸镁咀嚼片' AS drug_name, '1片' AS dosage, '咀嚼' AS usage_method, '每日三次' AS frequency, 7 AS duration_days, 1 AS quantity, 25.80 AS unit_price, 25.80 AS amount, '饭后嚼服' AS remarks
    UNION ALL SELECT 88302, 88213, 1006, '奥美拉唑肠溶胶囊', '20mg', '口服', '每日一次', 7, 1, 29.50, 29.50, '早餐前服用'
    UNION ALL SELECT 88303, 88214, 1029, '糠酸莫米松乳膏', '薄涂', '外用', '每日一次', 5, 1, 18.00, 18.00, '避免眼周使用'
    UNION ALL SELECT 88304, 88214, 1009, '氯雷他定片', '10mg', '口服', '每晚一次', 5, 1, 25.00, 25.00, '如嗜睡请避免驾驶'
    UNION ALL SELECT 88305, 88215, 1031, '桉柠蒎肠溶软胶囊', '0.3g', '口服', '每日三次', 7, 1, 48.00, 48.00, '凉开水送服'
    UNION ALL SELECT 88306, 88215, 1011, '布地奈德鼻喷雾剂', '每侧鼻孔1喷', '鼻喷', '每日一次', 7, 1, 62.00, 62.00, '已示范鼻喷方法'
    UNION ALL SELECT 88307, 88216, 1028, '枯草杆菌二联活菌颗粒', '1袋', '冲服', '每日两次', 5, 1, 33.50, 33.50, '温水冲服'
    UNION ALL SELECT 88308, 88216, 1015, '口服补液盐III', '1袋', '口服', '少量多次', 2, 1, 15.00, 15.00, '按说明兑水'
    UNION ALL SELECT 88309, 88218, 1023, '缬沙坦胶囊', '80mg', '口服', '每日一次', 14, 1, 36.20, 36.20, '规律服药并监测血压'
    UNION ALL SELECT 88310, 88218, 1024, '硝酸甘油片', '0.5mg', '舌下含服', '必要时', 1, 1, 15.00, 15.00, '胸痛时遵医嘱使用'
) seed
WHERE NOT EXISTS (SELECT 1 FROM dispense_item existing WHERE existing.id = seed.id);

INSERT INTO pharmacy_return_record (
    id, return_no, dispense_order_id, prescription_id, patient_id, charge_bill_id, payment_record_id,
    refund_record_id, reason, status, requested_by_staff_id, requested_at, completed_by_staff_id, completed_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.return_no, seed.dispense_order_id, seed.prescription_id, seed.patient_id, seed.charge_bill_id,
       seed.payment_record_id, seed.refund_record_id, seed.reason, seed.status, seed.requested_by_staff_id,
       seed.requested_at, seed.completed_by_staff_id, seed.completed_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 89211 AS id, 'PR202606230011' AS return_no, 88218 AS dispense_order_id, 85118 AS prescription_id, 1018 AS patient_id, 9218 AS charge_bill_id, 9368 AS payment_record_id, NULL AS refund_record_id, '患者需要药师再次核对硝酸甘油使用方法，暂未发药，不进入退费。' AS reason, 'MANUAL_CLOSED' AS status, 321 AS requested_by_staff_id, '2026-06-24 15:05:00' AS requested_at, 321 AS completed_by_staff_id, '2026-06-24 15:08:00' AS completed_at
) seed
WHERE NOT EXISTS (SELECT 1 FROM pharmacy_return_record existing WHERE existing.id = seed.id OR existing.return_no = seed.return_no);

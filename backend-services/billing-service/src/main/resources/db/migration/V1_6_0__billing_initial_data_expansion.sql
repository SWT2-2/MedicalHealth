UPDATE charge_item
SET item_name = '门诊挂号费'
WHERE item_name LIKE '%演示%';

INSERT INTO charge_bill (
    id, bill_no, business_type, business_id, patient_id, total_amount, paid_amount, refunded_amount, status, paid_at,
    source_service, medical_order_id, visit_case_id, registration_id, item_id, item_name, doctor_staff_id,
    doctor_profile_id, department_id, department_name, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.bill_no, seed.business_type, seed.business_id, seed.patient_id, seed.total_amount,
       seed.paid_amount, seed.refunded_amount, seed.status, seed.paid_at, seed.source_service, seed.medical_order_id,
       seed.visit_case_id, seed.registration_id, seed.item_id, seed.item_name, seed.doctor_staff_id,
       seed.doctor_profile_id, seed.department_id, seed.department_name, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9001 AS id, 'BILL202606220001' AS bill_no, 'REGISTRATION' AS business_type, 1001 AS business_id, 1001 AS patient_id, 30.00 AS total_amount, 30.00 AS paid_amount, 0.00 AS refunded_amount, 'PAID' AS status, NOW() - INTERVAL 2 HOUR AS paid_at, 'registration-service' AS source_service, NULL AS medical_order_id, NULL AS visit_case_id, 1001 AS registration_id, NULL AS item_id, '呼吸内科挂号费' AS item_name, 101 AS doctor_staff_id, 101 AS doctor_profile_id, 101 AS department_id, '呼吸内科' AS department_name
    UNION ALL SELECT 9002, 'BILL202606220002', 'REGISTRATION', 1002, 1002, 35.00, 35.00, 0.00, 'PAID', NOW() - INTERVAL 90 MINUTE, 'registration-service', NULL, NULL, 1002, NULL, '心血管内科挂号费', 102, 102, 102, '心血管内科'
    UNION ALL SELECT 9003, 'BILL202606220003', 'REGISTRATION', 1003, 1003, 28.00, 28.00, 0.00, 'PAID', NOW() - INTERVAL 70 MINUTE, 'registration-service', NULL, NULL, 1003, NULL, '消化内科挂号费', 103, 103, 103, '消化内科'
    UNION ALL SELECT 9004, 'BILL202606220004', 'REGISTRATION', 1004, 1004, 25.00, 0.00, 0.00, 'UNPAID', NULL, 'registration-service', NULL, NULL, 1004, NULL, '皮肤科挂号费', 105, 105, 105, '皮肤科'
    UNION ALL SELECT 9005, 'BILL202606220005', 'REGISTRATION', 1005, 1005, 25.00, 25.00, 0.00, 'PAID', NOW() - INTERVAL 55 MINUTE, 'registration-service', NULL, NULL, 1005, NULL, '耳鼻喉科挂号费', 106, 106, 106, '耳鼻喉科'
    UNION ALL SELECT 9006, 'BILL202606220006', 'REGISTRATION', 1006, 1006, 30.00, 30.00, 0.00, 'PAID', NOW() - INTERVAL 3 HOUR, 'registration-service', NULL, NULL, 1006, NULL, '儿科挂号费', 104, 104, 104, '儿科'
    UNION ALL SELECT 9101, 'BILL202606220101', 'EXAMINATION', 84001, 1002, 45.00, 45.00, 0.00, 'PAID', NOW() - INTERVAL 45 MINUTE, 'outpatient-service', 84001, 80002, 1002, 2003, '十二导联心电图', 102, 102, 102, '心血管内科'
    UNION ALL SELECT 9102, 'BILL202606220102', 'LAB_TEST', 84002, 1003, 96.00, 96.00, 0.00, 'PAID', NOW() - INTERVAL 40 MINUTE, 'outpatient-service', 84002, 80003, 1003, 2103, '肝肾功能', 103, 103, 103, '消化内科'
    UNION ALL SELECT 9103, 'BILL202606220103', 'EXAMINATION', 84003, 1003, 120.00, 120.00, 0.00, 'REFUNDING', NOW() - INTERVAL 35 MINUTE, 'outpatient-service', 84003, 80003, 1003, 2004, '腹部超声', 103, 103, 103, '消化内科'
    UNION ALL SELECT 9104, 'BILL202606220104', 'LAB_TEST', 84004, 1006, 35.00, 35.00, 0.00, 'PAID', NOW() - INTERVAL 2 HOUR, 'outpatient-service', 84004, 80005, 1006, 2101, '血常规', 104, 104, 104, '儿科'
    UNION ALL SELECT 9105, 'BILL202606220105', 'TREATMENT', 84005, 1006, 36.00, 36.00, 0.00, 'PAID', NOW() - INTERVAL 110 MINUTE, 'outpatient-service', 84005, 80005, 1006, 2201, '雾化吸入', 104, 104, 104, '儿科'
    UNION ALL SELECT 9106, 'BILL202606220106', 'TREATMENT', 84007, 1002, 25.00, 25.00, 0.00, 'PAID', NOW() - INTERVAL 30 MINUTE, 'outpatient-service', 84007, 80002, 1002, 2204, '门诊护理观察', 102, 102, 102, '心血管内科'
    UNION ALL SELECT 9201, 'BILL202606220201', 'PRESCRIPTION', 85001, 1005, 78.50, 78.50, 0.00, 'PAID', NOW() - INTERVAL 75 MINUTE, 'prescription-service', 84006, 80004, 1005, NULL, '鼻炎处方药品费', 106, 106, 106, '耳鼻喉科'
    UNION ALL SELECT 9202, 'BILL202606220202', 'PRESCRIPTION', 85002, 1003, 47.50, 0.00, 0.00, 'UNPAID', NULL, 'prescription-service', NULL, 80003, 1003, NULL, '消化内科处方药品费', 103, 103, 103, '消化内科'
) seed
WHERE NOT EXISTS (SELECT 1 FROM charge_bill existing WHERE existing.id = seed.id OR existing.bill_no = seed.bill_no);

INSERT INTO charge_item (charge_bill_id, item_name, unit_price, quantity, amount, business_source, refundable,
                         created_at, updated_at, created_by, updated_by, version)
SELECT seed.charge_bill_id, seed.item_name, seed.unit_price, seed.quantity, seed.amount, seed.business_source,
       TRUE, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9001 AS charge_bill_id, '呼吸内科挂号费' AS item_name, 30.00 AS unit_price, 1.00 AS quantity, 30.00 AS amount, 'REGISTRATION' AS business_source
    UNION ALL SELECT 9002, '心血管内科挂号费', 35.00, 1.00, 35.00, 'REGISTRATION'
    UNION ALL SELECT 9003, '消化内科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9004, '皮肤科挂号费', 25.00, 1.00, 25.00, 'REGISTRATION'
    UNION ALL SELECT 9005, '耳鼻喉科挂号费', 25.00, 1.00, 25.00, 'REGISTRATION'
    UNION ALL SELECT 9006, '儿科挂号费', 30.00, 1.00, 30.00, 'REGISTRATION'
    UNION ALL SELECT 9101, '十二导联心电图', 45.00, 1.00, 45.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9102, '肝肾功能', 96.00, 1.00, 96.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9103, '腹部超声', 120.00, 1.00, 120.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9104, '血常规', 35.00, 1.00, 35.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9105, '雾化吸入', 36.00, 1.00, 36.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9106, '门诊护理观察', 25.00, 1.00, 25.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9201, '鼻炎处方药品费', 78.50, 1.00, 78.50, 'PRESCRIPTION'
    UNION ALL SELECT 9202, '消化内科处方药品费', 47.50, 1.00, 47.50, 'PRESCRIPTION'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM charge_item existing
    WHERE existing.charge_bill_id = seed.charge_bill_id AND existing.item_name = seed.item_name
);

INSERT INTO payment_record (id, payment_no, charge_bill_id, amount, payment_method, status, paid_at, operator_source,
                            created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.payment_no, seed.charge_bill_id, seed.amount, 'SIMULATED_CASHIER', 'SUCCEEDED',
       seed.paid_at, seed.operator_source, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9301 AS id, 'PAY202606220001' AS payment_no, 9001 AS charge_bill_id, 30.00 AS amount, NOW() - INTERVAL 2 HOUR AS paid_at, 'patient' AS operator_source
    UNION ALL SELECT 9302, 'PAY202606220002', 9002, 35.00, NOW() - INTERVAL 90 MINUTE, 'patient'
    UNION ALL SELECT 9303, 'PAY202606220003', 9003, 28.00, NOW() - INTERVAL 70 MINUTE, 'patient'
    UNION ALL SELECT 9305, 'PAY202606220005', 9005, 25.00, NOW() - INTERVAL 55 MINUTE, 'cashier'
    UNION ALL SELECT 9306, 'PAY202606220006', 9006, 30.00, NOW() - INTERVAL 3 HOUR, 'patient'
    UNION ALL SELECT 9311, 'PAY202606220101', 9101, 45.00, NOW() - INTERVAL 45 MINUTE, 'patient'
    UNION ALL SELECT 9312, 'PAY202606220102', 9102, 96.00, NOW() - INTERVAL 40 MINUTE, 'cashier'
    UNION ALL SELECT 9313, 'PAY202606220103', 9103, 120.00, NOW() - INTERVAL 35 MINUTE, 'patient'
    UNION ALL SELECT 9314, 'PAY202606220104', 9104, 35.00, NOW() - INTERVAL 2 HOUR, 'patient'
    UNION ALL SELECT 9315, 'PAY202606220105', 9105, 36.00, NOW() - INTERVAL 110 MINUTE, 'patient'
    UNION ALL SELECT 9316, 'PAY202606220106', 9106, 25.00, NOW() - INTERVAL 30 MINUTE, 'cashier'
    UNION ALL SELECT 9321, 'PAY202606220201', 9201, 78.50, NOW() - INTERVAL 75 MINUTE, 'patient'
) seed
WHERE NOT EXISTS (SELECT 1 FROM payment_record existing WHERE existing.id = seed.id OR existing.payment_no = seed.payment_no);

INSERT INTO invoice_record (id, invoice_no, charge_bill_id, status, issued_at, printed_count, last_printed_at,
                            invoice_amount, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.invoice_no, seed.charge_bill_id, 'ISSUED', seed.issued_at, seed.printed_count, seed.issued_at,
       seed.invoice_amount, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9401 AS id, 'INV202606220001' AS invoice_no, 9001 AS charge_bill_id, NOW() - INTERVAL 110 MINUTE AS issued_at, 1 AS printed_count, 30.00 AS invoice_amount
    UNION ALL SELECT 9402, 'INV202606220002', 9101, NOW() - INTERVAL 40 MINUTE, 1, 45.00
    UNION ALL SELECT 9403, 'INV202606220003', 9201, NOW() - INTERVAL 70 MINUTE, 2, 78.50
) seed
WHERE NOT EXISTS (SELECT 1 FROM invoice_record existing WHERE existing.id = seed.id OR existing.invoice_no = seed.invoice_no);

INSERT INTO refund_record (id, refund_no, charge_bill_id, payment_record_id, business_type, business_id, patient_id,
                           amount, reason, status, allow_archive, operator_id, applied_at, processed_at,
                           created_at, updated_at, created_by, updated_by, version)
SELECT 9501, 'RF202606220001', 9103, 9313, 'EXAMINATION', 84003, 1003,
       120.00, '患者暂缓腹部超声检查，收费员登记取消申请', 'APPLIED', FALSE, 'cashier-demo',
       NOW() - INTERVAL 20 MINUTE, NULL, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM refund_record WHERE id = 9501 OR refund_no = 'RF202606220001');

INSERT INTO settlement_record (id, settlement_date, total_paid_amount, total_refunded_amount, status, payment_count,
                               refund_count, invoice_count, total_manual_closed_refund_amount, total_invoice_amount,
                               adjustment_amount, manual_closed_refund_count, confirmed_at, confirmed_by,
                               created_at, updated_at, created_by, updated_by, version)
SELECT 9601, CURRENT_DATE, 553.50, 0.00, 'GENERATED', 12, 0, 3, 0.00, 153.50,
       0.00, 0, NULL, NULL, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM settlement_record WHERE id = 9601 OR settlement_date = CURRENT_DATE);

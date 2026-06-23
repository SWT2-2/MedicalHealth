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
    SELECT 9011 AS id, 'BILL202606230011' AS bill_no, 'REGISTRATION' AS business_type, 1011 AS business_id, 1011 AS patient_id, 32.00 AS total_amount, 32.00 AS paid_amount, 0.00 AS refunded_amount, 'PAID' AS status, '2026-06-23 08:22:00' AS paid_at, 'registration-service' AS source_service, NULL AS medical_order_id, NULL AS visit_case_id, 1011 AS registration_id, NULL AS item_id, '呼吸内科挂号费' AS item_name, 121 AS doctor_staff_id, 121 AS doctor_profile_id, 101 AS department_id, '呼吸内科' AS department_name
    UNION ALL SELECT 9012, 'BILL202606230012', 'REGISTRATION', 1012, 1012, 32.00, 32.00, 0.00, 'PAID', '2026-06-23 08:36:00', 'registration-service', NULL, NULL, 1012, NULL, '心血管内科挂号费', 122, 122, 102, '心血管内科'
    UNION ALL SELECT 9013, 'BILL202606230013', 'REGISTRATION', 1013, 1013, 30.00, 30.00, 0.00, 'PAID', '2026-06-23 09:16:00', 'registration-service', NULL, NULL, 1013, NULL, '消化内科挂号费', 123, 123, 103, '消化内科'
    UNION ALL SELECT 9014, 'BILL202606230014', 'REGISTRATION', 1014, 1014, 28.00, 28.00, 0.00, 'PAID', '2026-06-23 09:52:00', 'registration-service', NULL, NULL, 1014, NULL, '皮肤科挂号费', 125, 125, 105, '皮肤科'
    UNION ALL SELECT 9015, 'BILL202606230015', 'REGISTRATION', 1015, 1015, 28.00, 28.00, 0.00, 'PAID', '2026-06-23 10:07:00', 'registration-service', NULL, NULL, 1015, NULL, '耳鼻喉科挂号费', 126, 126, 106, '耳鼻喉科'
    UNION ALL SELECT 9016, 'BILL202606230016', 'REGISTRATION', 1016, 1016, 28.00, 28.00, 0.00, 'PAID', '2026-06-23 10:22:00', 'registration-service', NULL, NULL, 1016, NULL, '儿科挂号费', 124, 124, 104, '儿科'
    UNION ALL SELECT 9017, 'BILL202606230017', 'REGISTRATION', 1017, 1017, 30.00, 30.00, 0.00, 'PAID', '2026-06-23 10:46:00', 'registration-service', NULL, NULL, 1017, NULL, '消化内科挂号费', 123, 123, 103, '消化内科'
    UNION ALL SELECT 9018, 'BILL202606230018', 'REGISTRATION', 1018, 1018, 32.00, 32.00, 0.00, 'PAID', '2026-06-23 11:06:00', 'registration-service', NULL, NULL, 1018, NULL, '心血管内科挂号费', 122, 122, 102, '心血管内科'
    UNION ALL SELECT 9019, 'BILL202606230019', 'REGISTRATION', 1019, 1019, 28.00, 28.00, 0.00, 'PAID', '2026-06-23 11:26:00', 'registration-service', NULL, NULL, 1019, NULL, '皮肤科挂号费', 125, 125, 105, '皮肤科'
    UNION ALL SELECT 9020, 'BILL202606230020', 'REGISTRATION', 1020, 1020, 28.00, 0.00, 0.00, 'UNPAID', NULL, 'registration-service', NULL, NULL, 1020, NULL, '耳鼻喉科挂号费', 126, 126, 106, '耳鼻喉科'
    UNION ALL SELECT 9112, 'BILL202606230112', 'EXAMINATION', 84102, 1012, 45.00, 45.00, 0.00, 'PAID', '2026-06-23 09:18:00', 'outpatient-service', 84102, 80102, 1012, 2003, '十二导联心电图', 122, 122, 102, '心血管内科'
    UNION ALL SELECT 9113, 'BILL202606230113', 'LAB_TEST', 84103, 1012, 58.00, 58.00, 0.00, 'PAID', '2026-06-23 09:19:00', 'outpatient-service', 84103, 80102, 1012, 2306, '血脂四项', 122, 122, 102, '心血管内科'
    UNION ALL SELECT 9114, 'BILL202606230114', 'LAB_TEST', 84104, 1013, 96.00, 0.00, 0.00, 'UNPAID', NULL, 'outpatient-service', 84104, 80103, 1013, 2103, '肝肾功能', 123, 123, 103, '消化内科'
    UNION ALL SELECT 9116, 'BILL202606230116', 'EXAMINATION', 84106, 1015, 130.00, 130.00, 0.00, 'REFUNDING', '2026-06-23 11:20:00', 'outpatient-service', 84106, 80105, 1015, 2302, '甲状腺超声', 126, 126, 106, '耳鼻喉科'
    UNION ALL SELECT 9118, 'BILL202606230118', 'LAB_TEST', 84108, 1016, 35.00, 35.00, 0.00, 'PAID', '2026-06-23 11:10:00', 'outpatient-service', 84108, 80106, 1016, 2101, '血常规', 124, 124, 104, '儿科'
    UNION ALL SELECT 9119, 'BILL202606230119', 'LAB_TEST', 84109, 1016, 42.00, 42.00, 0.00, 'PAID', '2026-06-23 11:11:00', 'outpatient-service', 84109, 80106, 1016, 2304, '电解质', 124, 124, 104, '儿科'
    UNION ALL SELECT 9120, 'BILL202606230120', 'TREATMENT', 84110, 1016, 25.00, 25.00, 0.00, 'PAID', '2026-06-23 11:12:00', 'outpatient-service', 84110, 80106, 1016, 2204, '门诊护理观察', 124, 124, 104, '儿科'
    UNION ALL SELECT 9121, 'BILL202606230121', 'LAB_TEST', 84111, 1018, 12.00, 12.00, 0.00, 'PAID', '2026-06-24 14:42:00', 'outpatient-service', 84111, 80108, 1018, 2305, '空腹血糖', 122, 122, 102, '心血管内科'
    UNION ALL SELECT 9123, 'BILL202606230123', 'TREATMENT', 84113, 1019, 78.00, 78.00, 0.00, 'PAID', '2026-06-24 14:50:00', 'outpatient-service', 84113, 80109, 1019, 2308, '小创面清创', 125, 125, 105, '皮肤科'
    UNION ALL SELECT 9213, 'BILL202606230213', 'PRESCRIPTION', 85113, 1013, 55.30, 0.00, 0.00, 'UNPAID', NULL, 'prescription-service', 84115, 80103, 1013, NULL, '急性胃炎处方药品费', 123, 123, 103, '消化内科'
    UNION ALL SELECT 9214, 'BILL202606230214', 'PRESCRIPTION', 85114, 1014, 43.00, 43.00, 0.00, 'PAID', '2026-06-23 10:50:00', 'prescription-service', 84105, 80104, 1014, NULL, '湿疹皮炎处方药品费', 125, 125, 105, '皮肤科'
    UNION ALL SELECT 9215, 'BILL202606230215', 'PRESCRIPTION', 85115, 1015, 110.00, 110.00, 0.00, 'PAID', '2026-06-23 11:05:00', 'prescription-service', 84107, 80105, 1015, NULL, '鼻窦炎处方药品费', 126, 126, 106, '耳鼻喉科'
    UNION ALL SELECT 9216, 'BILL202606230216', 'PRESCRIPTION', 85116, 1016, 48.50, 48.50, 0.00, 'PAID', '2026-06-23 11:25:00', 'prescription-service', 84114, 80106, 1016, NULL, '儿童腹泻处方药品费', 124, 124, 104, '儿科'
    UNION ALL SELECT 9218, 'BILL202606230218', 'PRESCRIPTION', 85118, 1018, 51.20, 51.20, 0.00, 'PAID', '2026-06-24 14:48:00', 'prescription-service', 84112, 80108, 1018, NULL, '血压随访处方药品费', 122, 122, 102, '心血管内科'
) seed
WHERE NOT EXISTS (SELECT 1 FROM charge_bill existing WHERE existing.id = seed.id OR existing.bill_no = seed.bill_no);

INSERT INTO charge_item (charge_bill_id, item_name, unit_price, quantity, amount, business_source, refundable,
                         created_at, updated_at, created_by, updated_by, version)
SELECT seed.charge_bill_id, seed.item_name, seed.unit_price, seed.quantity, seed.amount, seed.business_source,
       TRUE, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9011 AS charge_bill_id, '呼吸内科挂号费' AS item_name, 32.00 AS unit_price, 1.00 AS quantity, 32.00 AS amount, 'REGISTRATION' AS business_source
    UNION ALL SELECT 9012, '心血管内科挂号费', 32.00, 1.00, 32.00, 'REGISTRATION'
    UNION ALL SELECT 9013, '消化内科挂号费', 30.00, 1.00, 30.00, 'REGISTRATION'
    UNION ALL SELECT 9014, '皮肤科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9015, '耳鼻喉科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9016, '儿科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9017, '消化内科挂号费', 30.00, 1.00, 30.00, 'REGISTRATION'
    UNION ALL SELECT 9018, '心血管内科挂号费', 32.00, 1.00, 32.00, 'REGISTRATION'
    UNION ALL SELECT 9019, '皮肤科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9020, '耳鼻喉科挂号费', 28.00, 1.00, 28.00, 'REGISTRATION'
    UNION ALL SELECT 9112, '十二导联心电图', 45.00, 1.00, 45.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9113, '血脂四项', 58.00, 1.00, 58.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9114, '肝肾功能', 96.00, 1.00, 96.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9116, '甲状腺超声', 130.00, 1.00, 130.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9118, '血常规', 35.00, 1.00, 35.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9119, '电解质', 42.00, 1.00, 42.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9120, '门诊护理观察', 25.00, 1.00, 25.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9121, '空腹血糖', 12.00, 1.00, 12.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9123, '小创面清创', 78.00, 1.00, 78.00, 'MEDICAL_ORDER'
    UNION ALL SELECT 9213, '急性胃炎处方药品费', 55.30, 1.00, 55.30, 'PRESCRIPTION'
    UNION ALL SELECT 9214, '湿疹皮炎处方药品费', 43.00, 1.00, 43.00, 'PRESCRIPTION'
    UNION ALL SELECT 9215, '鼻窦炎处方药品费', 110.00, 1.00, 110.00, 'PRESCRIPTION'
    UNION ALL SELECT 9216, '儿童腹泻处方药品费', 48.50, 1.00, 48.50, 'PRESCRIPTION'
    UNION ALL SELECT 9218, '血压随访处方药品费', 51.20, 1.00, 51.20, 'PRESCRIPTION'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM charge_item existing
    WHERE existing.charge_bill_id = seed.charge_bill_id AND existing.item_name = seed.item_name
);

INSERT INTO payment_record (id, payment_no, charge_bill_id, amount, payment_method, status, paid_at, operator_source,
                            created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.payment_no, seed.charge_bill_id, seed.amount, seed.payment_method, 'SUCCEEDED',
       seed.paid_at, seed.operator_source, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9331 AS id, 'PAY202606230011' AS payment_no, 9011 AS charge_bill_id, 32.00 AS amount, 'SIMULATED_CASHIER' AS payment_method, '2026-06-23 08:22:00' AS paid_at, 'patient' AS operator_source
    UNION ALL SELECT 9332, 'PAY202606230012', 9012, 32.00, 'SIMULATED_CASHIER', '2026-06-23 08:36:00', 'patient'
    UNION ALL SELECT 9333, 'PAY202606230013', 9013, 30.00, 'SIMULATED_CASHIER', '2026-06-23 09:16:00', 'patient'
    UNION ALL SELECT 9334, 'PAY202606230014', 9014, 28.00, 'SIMULATED_CASHIER', '2026-06-23 09:52:00', 'patient'
    UNION ALL SELECT 9335, 'PAY202606230015', 9015, 28.00, 'SIMULATED_CASHIER', '2026-06-23 10:07:00', 'patient'
    UNION ALL SELECT 9336, 'PAY202606230016', 9016, 28.00, 'SIMULATED_CASHIER', '2026-06-23 10:22:00', 'patient'
    UNION ALL SELECT 9337, 'PAY202606230017', 9017, 30.00, 'SIMULATED_CASHIER', '2026-06-23 10:46:00', 'patient'
    UNION ALL SELECT 9338, 'PAY202606230018', 9018, 32.00, 'SIMULATED_CASHIER', '2026-06-23 11:06:00', 'patient'
    UNION ALL SELECT 9339, 'PAY202606230019', 9019, 28.00, 'SIMULATED_CASHIER', '2026-06-23 11:26:00', 'patient'
    UNION ALL SELECT 9342, 'PAY202606230112', 9112, 45.00, 'SIMULATED_CASHIER', '2026-06-23 09:18:00', 'cashier'
    UNION ALL SELECT 9343, 'PAY202606230113', 9113, 58.00, 'SIMULATED_CASHIER', '2026-06-23 09:19:00', 'cashier'
    UNION ALL SELECT 9346, 'PAY202606230116', 9116, 130.00, 'SIMULATED_CASHIER', '2026-06-23 11:20:00', 'cashier'
    UNION ALL SELECT 9348, 'PAY202606230118', 9118, 35.00, 'SIMULATED_CASHIER', '2026-06-23 11:10:00', 'patient'
    UNION ALL SELECT 9349, 'PAY202606230119', 9119, 42.00, 'SIMULATED_CASHIER', '2026-06-23 11:11:00', 'patient'
    UNION ALL SELECT 9350, 'PAY202606230120', 9120, 25.00, 'SIMULATED_CASHIER', '2026-06-23 11:12:00', 'patient'
    UNION ALL SELECT 9351, 'PAY202606230121', 9121, 12.00, 'SIMULATED_CASHIER', '2026-06-24 14:42:00', 'cashier'
    UNION ALL SELECT 9353, 'PAY202606230123', 9123, 78.00, 'SIMULATED_CASHIER', '2026-06-24 14:50:00', 'cashier'
    UNION ALL SELECT 9364, 'PAY202606230214', 9214, 43.00, 'SIMULATED_CASHIER', '2026-06-23 10:50:00', 'patient'
    UNION ALL SELECT 9365, 'PAY202606230215', 9215, 110.00, 'SIMULATED_CASHIER', '2026-06-23 11:05:00', 'patient'
    UNION ALL SELECT 9366, 'PAY202606230216', 9216, 48.50, 'SIMULATED_CASHIER', '2026-06-23 11:25:00', 'patient'
    UNION ALL SELECT 9368, 'PAY202606230218', 9218, 51.20, 'SIMULATED_CASHIER', '2026-06-24 14:48:00', 'cashier'
) seed
WHERE NOT EXISTS (SELECT 1 FROM payment_record existing WHERE existing.id = seed.id OR existing.payment_no = seed.payment_no);

INSERT INTO invoice_record (id, invoice_no, charge_bill_id, status, issued_at, printed_count, last_printed_at,
                            invoice_amount, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.invoice_no, seed.charge_bill_id, seed.status, seed.issued_at, seed.printed_count, seed.last_printed_at,
       seed.invoice_amount, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9411 AS id, 'INV202606230011' AS invoice_no, 9012 AS charge_bill_id, 'ISSUED' AS status, '2026-06-23 08:40:00' AS issued_at, 1 AS printed_count, '2026-06-23 08:40:00' AS last_printed_at, 32.00 AS invoice_amount
    UNION ALL SELECT 9412, 'INV202606230112', 9112, 'ISSUED', '2026-06-23 09:25:00', 1, '2026-06-23 09:25:00', 45.00
    UNION ALL SELECT 9413, 'INV202606230214', 9214, 'ISSUED', '2026-06-23 10:55:00', 1, '2026-06-23 10:55:00', 43.00
    UNION ALL SELECT 9414, 'INV202606230215', 9215, 'ISSUED', '2026-06-23 11:08:00', 2, '2026-06-23 11:12:00', 110.00
    UNION ALL SELECT 9415, 'INV202606230123', 9123, 'ISSUED', '2026-06-24 15:00:00', 1, '2026-06-24 15:00:00', 78.00
) seed
WHERE NOT EXISTS (SELECT 1 FROM invoice_record existing WHERE existing.id = seed.id OR existing.invoice_no = seed.invoice_no);

INSERT INTO refund_record (id, refund_no, charge_bill_id, payment_record_id, business_type, business_id, patient_id,
                           amount, reason, status, allow_archive, operator_id, applied_at, processed_at, closed_at,
                           created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.refund_no, seed.charge_bill_id, seed.payment_record_id, seed.business_type, seed.business_id,
       seed.patient_id, seed.amount, seed.reason, seed.status, seed.allow_archive, seed.operator_id,
       seed.applied_at, seed.processed_at, seed.closed_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9511 AS id, 'RF202606230011' AS refund_no, 9116 AS charge_bill_id, 9346 AS payment_record_id,
           'EXAMINATION' AS business_type, 84106 AS business_id, 1015 AS patient_id, 130.00 AS amount,
           '医生复核后取消非必要甲状腺超声检查' AS reason, 'APPLIED' AS status, FALSE AS allow_archive,
           'cashier_settlement_yang' AS operator_id, '2026-06-23 11:35:00' AS applied_at,
           NULL AS processed_at, NULL AS closed_at
    UNION ALL SELECT 9512 AS id, 'RF202606230012' AS refund_no, 9123 AS charge_bill_id, 9353 AS payment_record_id,
           'TREATMENT' AS business_type, 84113 AS business_id, 1019 AS patient_id, 20.00 AS amount,
           '实际耗材少于预估，收费员登记部分退费' AS reason, 'SUCCEEDED' AS status, TRUE AS allow_archive,
           'cashier_settlement_yang' AS operator_id, '2026-06-24 15:10:00' AS applied_at,
           '2026-06-24 15:18:00' AS processed_at, NULL AS closed_at
) seed
WHERE NOT EXISTS (SELECT 1 FROM refund_record existing WHERE existing.id = seed.id OR existing.refund_no = seed.refund_no);

INSERT INTO settlement_record (id, settlement_date, total_paid_amount, total_refunded_amount, status, payment_count,
                               refund_count, invoice_count, total_manual_closed_refund_amount, total_invoice_amount,
                               adjustment_amount, manual_closed_refund_count, confirmed_at, confirmed_by,
                               adjustment_confirmed_at, adjustment_confirmed_by, adjustment_reason,
                               exported_at, exported_by, export_format, export_count,
                               created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.settlement_date, seed.total_paid_amount, seed.total_refunded_amount, seed.status,
       seed.payment_count, seed.refund_count, seed.invoice_count, 0.00, seed.total_invoice_amount,
       seed.adjustment_amount, 0, seed.confirmed_at, seed.confirmed_by, seed.adjustment_confirmed_at,
       seed.adjustment_confirmed_by, seed.adjustment_reason, seed.exported_at, seed.exported_by,
       seed.export_format, seed.export_count, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9611 AS id, '2026-06-23' AS settlement_date, 866.50 AS total_paid_amount, 0.00 AS total_refunded_amount, 'CONFIRMED' AS status, 18 AS payment_count, 0 AS refund_count, 4 AS invoice_count, 230.00 AS total_invoice_amount, 0.00 AS adjustment_amount, '2026-06-23 18:00:00' AS confirmed_at, 'cashier_settlement_yang' AS confirmed_by, NULL AS adjustment_confirmed_at, NULL AS adjustment_confirmed_by, NULL AS adjustment_reason, '2026-06-23 18:05:00' AS exported_at, 'cashier_settlement_yang' AS exported_by, 'CSV' AS export_format, 1 AS export_count
    UNION ALL SELECT 9612 AS id, '2026-06-24' AS settlement_date, 201.20 AS total_paid_amount,
           20.00 AS total_refunded_amount, 'GENERATED' AS status, 3 AS payment_count, 1 AS refund_count,
           1 AS invoice_count, 78.00 AS total_invoice_amount, 0.00 AS adjustment_amount,
           NULL AS confirmed_at, NULL AS confirmed_by, NULL AS adjustment_confirmed_at,
           NULL AS adjustment_confirmed_by, NULL AS adjustment_reason, NULL AS exported_at,
           NULL AS exported_by, NULL AS export_format, 0 AS export_count
) seed
WHERE NOT EXISTS (SELECT 1 FROM settlement_record existing WHERE existing.id = seed.id OR existing.settlement_date = seed.settlement_date);

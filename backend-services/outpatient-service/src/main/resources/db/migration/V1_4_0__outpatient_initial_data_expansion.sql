UPDATE visit_case
SET doctor_name = '王医生',
    department_name = '内科'
WHERE doctor_name LIKE '%演示%';

INSERT INTO visit_case (
    id, visit_no, registration_id, patient_id, department_id, department_name, doctor_profile_id, doctor_staff_id,
    doctor_name, appointment_date, charge_bill_id, status, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.visit_no, seed.registration_id, seed.patient_id, seed.department_id, seed.department_name,
       seed.doctor_profile_id, seed.doctor_staff_id, seed.doctor_name, seed.appointment_date,
       seed.charge_bill_id, seed.status, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 80001 AS id, 'VIS202606220001' AS visit_no, 1001 AS registration_id, 1001 AS patient_id, 101 AS department_id, '呼吸内科' AS department_name, 101 AS doctor_profile_id, 101 AS doctor_staff_id, '林雨辰' AS doctor_name, '2026-06-23' AS appointment_date, 9001 AS charge_bill_id, 'WAITING' AS status
    UNION ALL SELECT 80002, 'VIS202606220002', 1002, 1002, 102, '心血管内科', 102, 102, '周明远', '2026-06-23', 9002, 'IN_CONSULTATION'
    UNION ALL SELECT 80003, 'VIS202606220003', 1003, 1003, 103, '消化内科', 103, 103, '韩清', '2026-06-23', 9003, 'ORDER_CONFIRMED'
    UNION ALL SELECT 80004, 'VIS202606220004', 1005, 1005, 106, '耳鼻喉科', 106, 106, '唐一鸣', '2026-06-24', 9005, 'COMPLETED'
    UNION ALL SELECT 80005, 'VIS202606220005', 1006, 1006, 104, '儿科', 104, 104, '叶欣然', '2026-06-25', 9006, 'COMPLETED'
) seed
WHERE NOT EXISTS (SELECT 1 FROM visit_case existing WHERE existing.id = seed.id OR existing.visit_no = seed.visit_no);

INSERT INTO initial_consultation_record (id, visit_case_id, chief_complaint, present_illness, physical_exam,
                                         created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.chief_complaint, seed.present_illness, seed.physical_exam,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 81001 AS id, 80002 AS visit_case_id, '胸闷心悸半天' AS chief_complaint, '患者半天前出现胸闷心悸，活动后明显，无晕厥。既往高血压。' AS present_illness, '血压 150/92mmHg，心率 96 次/分，律齐。' AS physical_exam
    UNION ALL SELECT 81002, 80003, '反酸上腹痛一周', '餐后反酸、上腹部隐痛，无黑便呕血。', '腹软，上腹轻压痛，无反跳痛。'
    UNION ALL SELECT 81003, 80004, '鼻塞咽痛五天', '鼻塞流涕，咽痛，无发热和呼吸困难。', '咽部轻度充血，扁桃体无明显脓点。'
    UNION ALL SELECT 81004, 80005, '儿童发热咳嗽两天', '患儿发热最高 38.5 摄氏度，伴咳嗽，无喘憋。', '精神尚可，咽红，肺部未闻及明显湿啰音。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM initial_consultation_record existing WHERE existing.id = seed.id OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO diagnosis_record (id, visit_case_id, diagnosis_code, diagnosis_name, primary_diagnosis, doctor_staff_id,
                              created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.diagnosis_code, seed.diagnosis_name, seed.primary_diagnosis, seed.doctor_staff_id,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 82001 AS id, 80002 AS visit_case_id, 'R07.4' AS diagnosis_code, '胸痛待查' AS diagnosis_name, TRUE AS primary_diagnosis, 102 AS doctor_staff_id
    UNION ALL SELECT 82002, 80003, 'K21.9', '胃食管反流病', TRUE, 103
    UNION ALL SELECT 82003, 80004, 'J31.0', '慢性鼻炎急性加重', TRUE, 106
    UNION ALL SELECT 82004, 80005, 'J06.9', '急性上呼吸道感染', TRUE, 104
) seed
WHERE NOT EXISTS (SELECT 1 FROM diagnosis_record existing WHERE existing.id = seed.id);

INSERT INTO ai_suggestion_draft (id, visit_case_id, suggestion_type, content_json, source, status,
                                 created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.suggestion_type, seed.content_json, 'SPRING_AI', seed.status,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 83001 AS id, 80002 AS visit_case_id, 'MEDICAL_ORDER' AS suggestion_type, '{"aiRecordNo":"AIR-SEED-ORDER-80002","examSuggestions":["十二导联心电图"],"labSuggestions":["心肌酶谱"],"treatmentSuggestions":[],"doctorReviewRequired":true}' AS content_json, 'DRAFT' AS status
    UNION ALL SELECT 83002, 80003, 'MEDICAL_ORDER', '{"aiRecordNo":"AIR-SEED-ORDER-80003","examSuggestions":["腹部超声"],"labSuggestions":["肝肾功能"],"treatmentSuggestions":[],"doctorReviewRequired":true}', 'ACCEPTED'
    UNION ALL SELECT 83003, 80005, 'MEDICAL_ORDER', '{"aiRecordNo":"AIR-SEED-ORDER-80005","examSuggestions":[],"labSuggestions":["血常规","C 反应蛋白"],"treatmentSuggestions":["雾化吸入"],"doctorReviewRequired":true}', 'ACCEPTED'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_suggestion_draft existing WHERE existing.id = seed.id);

INSERT INTO medical_order (id, visit_case_id, order_type, item_id, item_name, quantity, instructions,
                           confirmed_by_staff_id, charge_bill_id, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.order_type, seed.item_id, seed.item_name, seed.quantity, seed.instructions,
       seed.confirmed_by_staff_id, seed.charge_bill_id, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 84001 AS id, 80002 AS visit_case_id, 'EXAMINATION' AS order_type, 2003 AS item_id, '十二导联心电图' AS item_name, 1 AS quantity, '胸闷心悸评估，完成后回传结果。' AS instructions, 102 AS confirmed_by_staff_id, 9101 AS charge_bill_id
    UNION ALL SELECT 84002, 80003, 'LAB_TEST', 2103, '肝肾功能', 1, '评估用药前基础指标。', 103, 9102
    UNION ALL SELECT 84003, 80003, 'EXAMINATION', 2004, '腹部超声', 1, '排查胆囊及肝胆胰脾情况。', 103, 9103
    UNION ALL SELECT 84004, 80005, 'LAB_TEST', 2101, '血常规', 1, '儿童发热咳嗽初筛。', 104, 9104
    UNION ALL SELECT 84005, 80005, 'TREATMENT', 2201, '雾化吸入', 1, '咳嗽明显时按医嘱执行。', 104, 9105
    UNION ALL SELECT 84006, 80004, 'PRESCRIPTION', NULL, '鼻炎处方', 1, '医生确认处方后收费。', 106, 9201
    UNION ALL SELECT 84007, 80002, 'TREATMENT', 2204, '门诊护理观察', 1, '胸闷心悸观察生命体征。', 102, 9106
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_order existing WHERE existing.id = seed.id);

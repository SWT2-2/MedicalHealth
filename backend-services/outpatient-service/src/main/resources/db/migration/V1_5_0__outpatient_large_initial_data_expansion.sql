INSERT INTO visit_case (
    id, visit_no, registration_id, patient_id, department_id, department_name, doctor_profile_id, doctor_staff_id,
    doctor_name, appointment_date, charge_bill_id, status, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.visit_no, seed.registration_id, seed.patient_id, seed.department_id, seed.department_name,
       seed.doctor_profile_id, seed.doctor_staff_id, seed.doctor_name, seed.appointment_date,
       seed.charge_bill_id, seed.status, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 80101 AS id, 'VIS202606230011' AS visit_no, 1011 AS registration_id, 1011 AS patient_id, 101 AS department_id, '呼吸内科' AS department_name, 121 AS doctor_profile_id, 121 AS doctor_staff_id, '陈知远' AS doctor_name, '2026-06-23' AS appointment_date, 9011 AS charge_bill_id, 'WAITING' AS status
    UNION ALL SELECT 80102, 'VIS202606230012', 1012, 1012, 102, '心血管内科', 122, 122, '罗安琪', '2026-06-23', 9012, 'ORDER_CONFIRMED'
    UNION ALL SELECT 80103, 'VIS202606230013', 1013, 1013, 103, '消化内科', 123, 123, '秦牧', '2026-06-23', 9013, 'ORDER_CONFIRMED'
    UNION ALL SELECT 80104, 'VIS202606230014', 1014, 1014, 105, '皮肤科', 125, 125, '高岚', '2026-06-23', 9014, 'COMPLETED'
    UNION ALL SELECT 80105, 'VIS202606230015', 1015, 1015, 106, '耳鼻喉科', 126, 126, '冯越', '2026-06-23', 9015, 'COMPLETED'
    UNION ALL SELECT 80106, 'VIS202606230016', 1016, 1016, 104, '儿科', 124, 124, '陆嘉宁', '2026-06-23', 9016, 'COMPLETED'
    UNION ALL SELECT 80107, 'VIS202606230017', 1017, 1017, 103, '消化内科', 123, 123, '秦牧', '2026-06-24', 9017, 'WAITING'
    UNION ALL SELECT 80108, 'VIS202606230018', 1018, 1018, 102, '心血管内科', 122, 122, '罗安琪', '2026-06-24', 9018, 'COMPLETED'
    UNION ALL SELECT 80109, 'VIS202606230019', 1019, 1019, 105, '皮肤科', 125, 125, '高岚', '2026-06-24', 9019, 'IN_CONSULTATION'
) seed
WHERE NOT EXISTS (SELECT 1 FROM visit_case existing WHERE existing.id = seed.id OR existing.visit_no = seed.visit_no);

INSERT INTO initial_consultation_record (id, visit_case_id, chief_complaint, present_illness, physical_exam,
                                         created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.chief_complaint, seed.present_illness, seed.physical_exam,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 81102 AS id, 80102 AS visit_case_id, '胸痛胸闷 30 分钟' AS chief_complaint, '胸骨后压榨感，出汗，休息后缓解，既往高血压。' AS present_illness, '血压 158/94mmHg，心率 92 次/分，心律齐。' AS physical_exam
    UNION ALL SELECT 81103, 80103, '反酸烧心腹胀一月', '餐后反酸，夜间平卧加重，无呕血黑便。', '腹软，上腹轻压痛，无反跳痛。'
    UNION ALL SELECT 81104, 80104, '皮疹瘙痒两周', '躯干四肢散在红斑丘疹，搔抓后加重。', '皮肤散在红斑丘疹，局部抓痕，无渗出。'
    UNION ALL SELECT 81105, 80105, '鼻塞黄涕伴面部胀痛十天', '鼻塞、黄涕、面颊胀痛，嗅觉下降。', '鼻黏膜充血，鼻腔少量脓性分泌物。'
    UNION ALL SELECT 81106, 80106, '儿童发热腹泻一天', '发热最高 38.2 摄氏度，腹泻三次，精神尚可。', '咽稍红，腹软，无明显脱水体征。'
    UNION ALL SELECT 81108, 80108, '头痛伴血压升高三天', '未规律服用降压药，无肢体无力和言语不清。', '血压 160/96mmHg，神经系统查体未见定位体征。'
    UNION ALL SELECT 81109, 80109, '小腿擦伤渗液两天', '骑车摔倒后右小腿擦伤，局部渗液，无发热。', '右小腿表浅擦伤约 4cm，少量渗液，周围轻度红肿。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM initial_consultation_record existing WHERE existing.id = seed.id OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO diagnosis_record (id, visit_case_id, diagnosis_code, diagnosis_name, primary_diagnosis, doctor_staff_id,
                              created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.diagnosis_code, seed.diagnosis_name, seed.primary_diagnosis, seed.doctor_staff_id,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 82102 AS id, 80102 AS visit_case_id, 'R07.4' AS diagnosis_code, '胸痛待查' AS diagnosis_name, TRUE AS primary_diagnosis, 122 AS doctor_staff_id
    UNION ALL SELECT 82103, 80103, 'K21.9', '胃食管反流病', TRUE, 123
    UNION ALL SELECT 82104, 80104, 'L30.9', '湿疹样皮炎', TRUE, 125
    UNION ALL SELECT 82105, 80105, 'J01.9', '急性鼻窦炎', TRUE, 126
    UNION ALL SELECT 82106, 80106, 'A09.9', '急性胃肠炎', TRUE, 124
    UNION ALL SELECT 82108, 80108, 'I10.x00', '原发性高血压', TRUE, 122
    UNION ALL SELECT 82109, 80109, 'S80.811', '小腿擦伤', TRUE, 125
) seed
WHERE NOT EXISTS (SELECT 1 FROM diagnosis_record existing WHERE existing.id = seed.id);

INSERT INTO ai_suggestion_draft (id, visit_case_id, suggestion_type, content_json, source, status,
                                 created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.suggestion_type, seed.content_json, 'SPRING_AI', seed.status,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 83102 AS id, 80102 AS visit_case_id, 'MEDICAL_ORDER' AS suggestion_type, '{"aiRecordNo":"AIR-SEED-ORDER-80102","examSuggestions":["十二导联心电图"],"labSuggestions":["电解质","血脂四项"],"doctorReviewRequired":true}' AS content_json, 'ACCEPTED' AS status
    UNION ALL SELECT 83103, 80103, 'MEDICAL_ORDER', '{"aiRecordNo":"AIR-SEED-ORDER-80103","labSuggestions":["肝肾功能"],"prescriptionTemplate":"TPL-DIG-GASTRITIS","doctorReviewRequired":true}', 'ACCEPTED'
    UNION ALL SELECT 83106, 80106, 'MEDICAL_ORDER', '{"aiRecordNo":"AIR-SEED-ORDER-80106","labSuggestions":["血常规","电解质"],"prescriptionTemplate":"TPL-PEDS-DIARRHEA","doctorReviewRequired":true}', 'ACCEPTED'
    UNION ALL SELECT 83109, 80109, 'MEDICAL_ORDER', '{"aiRecordNo":"AIR-SEED-ORDER-80109","treatmentSuggestions":["小创面清创"],"doctorReviewRequired":true}', 'DRAFT'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_suggestion_draft existing WHERE existing.id = seed.id);

INSERT INTO medical_order (id, visit_case_id, order_type, item_id, item_name, quantity, instructions,
                           confirmed_by_staff_id, charge_bill_id, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.visit_case_id, seed.order_type, seed.item_id, seed.item_name, seed.quantity, seed.instructions,
       seed.confirmed_by_staff_id, seed.charge_bill_id, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 84102 AS id, 80102 AS visit_case_id, 'EXAMINATION' AS order_type, 2003 AS item_id, '十二导联心电图' AS item_name, 1 AS quantity, '胸痛胸闷评估，完成后回传结果。' AS instructions, 122 AS confirmed_by_staff_id, 9112 AS charge_bill_id
    UNION ALL SELECT 84103, 80102, 'LAB_TEST', 2306, '血脂四项', 1, '评估心血管危险因素。', 122, 9113
    UNION ALL SELECT 84104, 80103, 'LAB_TEST', 2103, '肝肾功能', 1, '用药前基础指标。', 123, 9114
    UNION ALL SELECT 84105, 80104, 'PRESCRIPTION', NULL, '湿疹皮炎处方', 1, '确认处方后收费。', 125, 9214
    UNION ALL SELECT 84106, 80105, 'EXAMINATION', 2302, '甲状腺超声', 1, '颈部不适鉴别检查，完成后回传结果。', 126, 9116
    UNION ALL SELECT 84107, 80105, 'PRESCRIPTION', NULL, '鼻窦炎处方', 1, '确认处方后收费。', 126, 9215
    UNION ALL SELECT 84108, 80106, 'LAB_TEST', 2101, '血常规', 1, '儿童发热腹泻评估感染情况。', 124, 9118
    UNION ALL SELECT 84109, 80106, 'LAB_TEST', 2304, '电解质', 1, '腹泻补液风险评估。', 124, 9119
    UNION ALL SELECT 84110, 80106, 'TREATMENT', 2204, '门诊护理观察', 1, '评估体温、精神状态和补液情况。', 124, 9120
    UNION ALL SELECT 84111, 80108, 'LAB_TEST', 2305, '空腹血糖', 1, '高血压危险因素筛查。', 122, 9121
    UNION ALL SELECT 84112, 80108, 'PRESCRIPTION', NULL, '血压随访处方', 1, '确认处方后收费。', 122, 9218
    UNION ALL SELECT 84113, 80109, 'TREATMENT', 2308, '小创面清创', 1, '小腿擦伤清创换药。', 125, 9123
    UNION ALL SELECT 84114, 80106, 'PRESCRIPTION', NULL, '儿童腹泻处方', 1, '确认处方后收费。', 124, 9216
    UNION ALL SELECT 84115, 80103, 'PRESCRIPTION', NULL, '急性胃炎处方', 1, '确认处方后收费。', 123, 9213
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_order existing WHERE existing.id = seed.id);

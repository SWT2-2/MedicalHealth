USE his_catalog;

UPDATE department
SET description = REPLACE(description, '演示', '门诊')
WHERE description LIKE '%演示%';

UPDATE prescription_template
SET description = REPLACE(description, '演示', '门诊常用')
WHERE description LIKE '%演示%';

INSERT INTO department (id, code, name, department_type, location, triage_enabled, triage_keywords, description, sort_order,
                        status, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.code, seed.name, seed.department_type, seed.location, seed.triage_enabled, seed.triage_keywords,
       seed.description, seed.sort_order, 'ENABLED', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 101 AS id, 'DEPT-RESP' AS code, '呼吸内科' AS name, 'CLINICAL' AS department_type, '门诊楼 3F A区' AS location, 1 AS triage_enabled, '咳嗽,发热,胸闷,气短,哮喘' AS triage_keywords, '呼吸系统常见病和慢病门诊' AS description, 11 AS sort_order
    UNION ALL SELECT 102, 'DEPT-CARD', '心血管内科', 'CLINICAL', '门诊楼 3F B区', 1, '胸痛,心悸,高血压,气短', '胸痛和心血管慢病门诊', 12
    UNION ALL SELECT 103, 'DEPT-DIG', '消化内科', 'CLINICAL', '门诊楼 4F A区', 1, '腹痛,腹泻,反酸,呕吐', '消化系统常见病门诊', 13
    UNION ALL SELECT 104, 'DEPT-PEDS', '儿科', 'CLINICAL', '门诊楼 2F A区', 1, '儿童发热,咳嗽,腹泻,皮疹', '儿童常见病门诊', 14
    UNION ALL SELECT 105, 'DEPT-DERM', '皮肤科', 'CLINICAL', '门诊楼 4F B区', 1, '皮疹,瘙痒,湿疹,荨麻疹', '皮肤病门诊', 15
    UNION ALL SELECT 106, 'DEPT-ENT', '耳鼻喉科', 'CLINICAL', '门诊楼 4F C区', 1, '咽痛,耳痛,鼻塞,鼻出血', '耳鼻喉常见病门诊', 16
    UNION ALL SELECT 201, 'DEPT-RAD', '影像科', 'MEDICAL_TECH', '医技楼 2F', 0, NULL, '放射、CT、超声等检查执行科室', 31
    UNION ALL SELECT 202, 'DEPT-LAB-CENTER', '检验中心', 'MEDICAL_TECH', '医技楼 1F', 0, NULL, '血液、尿液、生化和免疫检验科室', 32
    UNION ALL SELECT 301, 'DEPT-PHARMACY', '门诊药房', 'PHARMACY', '门诊楼 1F', 0, NULL, '门诊处方调剂和发药窗口', 41
    UNION ALL SELECT 401, 'DEPT-CASHIER', '收费处', 'ADMIN', '门诊楼 1F', 0, NULL, '挂号、缴费、发票和日结窗口', 51
    UNION ALL SELECT 501, 'DEPT-TREAT', '门诊处置室', 'TREATMENT', '门诊楼 2F B区', 0, NULL, '雾化、注射、换药等门诊处置', 61
) seed
WHERE NOT EXISTS (SELECT 1 FROM department existing WHERE existing.id = seed.id OR existing.code = seed.code);

INSERT INTO staff_profile (id, staff_no, name, staff_role, department_id, department_name, title, phone, status,
                           auth_account_id, account_binding_status, tenant, created_at, updated_at,
                           created_by, updated_by, version)
SELECT seed.id, seed.staff_no, seed.name, seed.staff_role, d.id, d.name, seed.title, seed.phone, 'ACTIVE',
       seed.auth_account_id, 'BOUND', 'default', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 101 AS id, 'DOC-RESP-001' AS staff_no, '林雨辰' AS name, 'DOCTOR' AS staff_role, 'DEPT-RESP' AS dept_code, '主任医师' AS title, '13910000101' AS phone, 100101 AS auth_account_id
    UNION ALL SELECT 102, 'DOC-CARD-001', '周明远', 'DOCTOR', 'DEPT-CARD', '副主任医师', '13910000102', 100102
    UNION ALL SELECT 103, 'DOC-DIG-001', '韩清', 'DOCTOR', 'DEPT-DIG', '主治医师', '13910000103', 100103
    UNION ALL SELECT 104, 'DOC-PEDS-001', '叶欣然', 'DOCTOR', 'DEPT-PEDS', '副主任医师', '13910000104', 100104
    UNION ALL SELECT 105, 'DOC-DERM-001', '许静', 'DOCTOR', 'DEPT-DERM', '主治医师', '13910000105', 100105
    UNION ALL SELECT 106, 'DOC-ENT-001', '唐一鸣', 'DOCTOR', 'DEPT-ENT', '主治医师', '13910000106', 100106
    UNION ALL SELECT 201, 'RAD-001', '沈放', 'MEDICAL_TECHNICIAN', 'DEPT-RAD', '检查医师', '13910000201', 100107
    UNION ALL SELECT 202, 'LAB-001', '高敏', 'MEDICAL_TECHNICIAN', 'DEPT-LAB-CENTER', '主管检验师', '13910000202', 100108
    UNION ALL SELECT 301, 'PHA-001', '罗宁', 'PHARMACIST', 'DEPT-PHARMACY', '主管药师', '13910000301', 100109
    UNION ALL SELECT 401, 'CAS-001', '赵晨', 'CASHIER', 'DEPT-CASHIER', '收费员', '13910000401', 100110
    UNION ALL SELECT 501, 'TRT-001', '程护士', 'TREATMENT_OPERATOR', 'DEPT-TREAT', '主管护师', '13910000501', 100111
) seed
JOIN department d ON d.code = seed.dept_code
WHERE NOT EXISTS (
    SELECT 1 FROM staff_profile existing
    WHERE existing.id = seed.id OR existing.staff_no = seed.staff_no OR existing.auth_account_id = seed.auth_account_id
);

INSERT INTO doctor_profile (id, staff_id, specialty, introduction, registration_fee, consultation_capacity, can_register,
                            created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, s.id, seed.specialty, seed.introduction, seed.registration_fee, seed.consultation_capacity, 1,
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 101 AS id, 'DOC-RESP-001' AS staff_no, '呼吸道感染、哮喘、慢阻肺' AS specialty, '擅长咳嗽、胸闷气短和呼吸慢病管理。' AS introduction, 30.00 AS registration_fee, 36 AS consultation_capacity
    UNION ALL SELECT 102, 'DOC-CARD-001', '胸痛评估、高血压、心律失常', '擅长胸痛初筛、心血管慢病随访和用药调整。', 35.00, 32
    UNION ALL SELECT 103, 'DOC-DIG-001', '胃肠炎、反流、腹痛', '擅长消化道常见病诊疗和检查适应证评估。', 28.00, 34
    UNION ALL SELECT 104, 'DOC-PEDS-001', '儿童发热、咳嗽、腹泻', '擅长儿童常见病分诊和用药安全评估。', 30.00, 30
    UNION ALL SELECT 105, 'DOC-DERM-001', '湿疹、荨麻疹、感染性皮肤病', '擅长皮疹鉴别和皮肤用药指导。', 25.00, 30
    UNION ALL SELECT 106, 'DOC-ENT-001', '咽喉炎、鼻炎、中耳炎', '擅长耳鼻喉常见病诊治。', 25.00, 30
) seed
JOIN staff_profile s ON s.staff_no = seed.staff_no
WHERE NOT EXISTS (SELECT 1 FROM doctor_profile existing WHERE existing.id = seed.id OR existing.staff_id = s.id);

INSERT INTO doctor_schedule (doctor_profile_id, staff_id, doctor_name, department_id, department_name,
                             schedule_date, time_slot, total_quota, remaining_quota, registration_fee, status, source,
                             created_at, updated_at, created_by, updated_by, version)
SELECT dp.id, s.id, s.name, s.department_id, s.department_name,
       days.schedule_date,
       slots.time_slot,
       CASE WHEN slots.time_slot = 'MORNING' THEN 30 ELSE 24 END,
       CASE WHEN slots.time_slot = 'MORNING' THEN 30 ELSE 24 END,
       dp.registration_fee, 'OPEN', 'INITIAL_DATA', NOW(6), NOW(6), 'system', 'system', 0
FROM doctor_profile dp
JOIN staff_profile s ON s.id = dp.staff_id
JOIN (
    SELECT '2026-06-23' AS schedule_date
    UNION ALL SELECT '2026-06-24'
    UNION ALL SELECT '2026-06-25'
    UNION ALL SELECT '2026-06-26'
    UNION ALL SELECT '2026-06-27'
    UNION ALL SELECT '2026-06-28'
    UNION ALL SELECT '2026-06-29'
) days
JOIN (
    SELECT 'MORNING' AS time_slot UNION ALL SELECT 'AFTERNOON'
) slots
WHERE s.staff_no IN ('DOC-RESP-001', 'DOC-CARD-001', 'DOC-DIG-001', 'DOC-PEDS-001', 'DOC-DERM-001', 'DOC-ENT-001')
  AND NOT EXISTS (
      SELECT 1 FROM doctor_schedule existing
      WHERE existing.doctor_profile_id = dp.id
        AND existing.department_id = s.department_id
        AND existing.schedule_date = days.schedule_date
        AND existing.time_slot = slots.time_slot
  );

INSERT INTO medicine_catalog (id, medicine_code, generic_name, trade_name, specification, dosage_form, unit, price,
                              stock_unit, status, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.medicine_code, seed.generic_name, seed.trade_name, seed.specification, seed.dosage_form,
       seed.unit, seed.price, seed.stock_unit, 'ENABLED', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'MED-RESP-001' AS medicine_code, '盐酸氨溴索口服液' AS generic_name, '沐舒坦' AS trade_name, '100ml/瓶' AS specification, '口服液' AS dosage_form, '瓶' AS unit, 28.50 AS price, '瓶' AS stock_unit
    UNION ALL SELECT 1002, 'MED-RESP-002', '孟鲁司特钠片', '顺尔宁', '10mg*5片', '片剂', '盒', 39.80, '盒'
    UNION ALL SELECT 1003, 'MED-RESP-003', '沙丁胺醇气雾剂', '万托林', '100ug*200揿', '气雾剂', '支', 32.00, '支'
    UNION ALL SELECT 1004, 'MED-CARD-001', '苯磺酸氨氯地平片', '络活喜', '5mg*7片', '片剂', '盒', 24.60, '盒'
    UNION ALL SELECT 1005, 'MED-CARD-002', '酒石酸美托洛尔片', '倍他乐克', '25mg*20片', '片剂', '盒', 17.90, '盒'
    UNION ALL SELECT 1006, 'MED-DIG-001', '奥美拉唑肠溶胶囊', '洛赛克', '20mg*14粒', '胶囊剂', '盒', 29.50, '盒'
    UNION ALL SELECT 1007, 'MED-DIG-002', '蒙脱石散', '思密达', '3g*10袋', '散剂', '盒', 18.00, '盒'
    UNION ALL SELECT 1008, 'MED-PEDS-001', '对乙酰氨基酚混悬滴剂', '泰诺林', '15ml/瓶', '滴剂', '瓶', 22.00, '瓶'
    UNION ALL SELECT 1009, 'MED-DERM-001', '氯雷他定片', '开瑞坦', '10mg*6片', '片剂', '盒', 25.00, '盒'
    UNION ALL SELECT 1010, 'MED-DERM-002', '炉甘石洗剂', '炉甘石洗剂', '100ml/瓶', '外用洗剂', '瓶', 9.80, '瓶'
    UNION ALL SELECT 1011, 'MED-ENT-001', '布地奈德鼻喷雾剂', '雷诺考特', '64ug*120喷', '喷雾剂', '支', 62.00, '支'
    UNION ALL SELECT 1012, 'MED-ENT-002', '西地碘含片', '华素片', '1.5mg*24片', '含片', '盒', 16.50, '盒'
    UNION ALL SELECT 1013, 'MED-COM-001', '头孢呋辛酯片', '达力新', '0.25g*12片', '片剂', '盒', 36.00, '盒'
    UNION ALL SELECT 1014, 'MED-COM-002', '布洛芬缓释胶囊', '芬必得', '0.3g*20粒', '胶囊剂', '盒', 18.50, '盒'
    UNION ALL SELECT 1015, 'MED-COM-003', '口服补液盐III', '口服补液盐', '5.125g*6袋', '散剂', '盒', 15.00, '盒'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medicine_catalog existing WHERE existing.id = seed.id OR existing.medicine_code = seed.medicine_code);

INSERT INTO medical_item (id, item_code, name, item_type, price, execution_department_id, execution_department_name,
                          sample_requirement, body_part, treatment_instruction, status,
                          created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.item_code, seed.name, seed.item_type, seed.price, d.id, d.name, seed.sample_requirement,
       seed.body_part, seed.treatment_instruction, 'ENABLED', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 2001 AS id, 'EXAM-CHEST-XRAY' AS item_code, '胸片正侧位' AS name, 'EXAMINATION' AS item_type, 88.00 AS price, 'DEPT-RAD' AS dept_code, NULL AS sample_requirement, '胸部' AS body_part, NULL AS treatment_instruction
    UNION ALL SELECT 2002, 'EXAM-CHEST-CT', '胸部CT平扫', 'EXAMINATION', 260.00, 'DEPT-RAD', NULL, '胸部', NULL
    UNION ALL SELECT 2003, 'EXAM-ECG', '十二导联心电图', 'EXAMINATION', 45.00, 'DEPT-RAD', NULL, '心脏', NULL
    UNION ALL SELECT 2004, 'EXAM-ABDOMEN-US', '腹部超声', 'EXAMINATION', 120.00, 'DEPT-RAD', NULL, '腹部', NULL
    UNION ALL SELECT 2101, 'LAB-BLOOD-RT', '血常规', 'LAB_TEST', 35.00, 'DEPT-LAB-CENTER', '静脉血 2ml', NULL, NULL
    UNION ALL SELECT 2102, 'LAB-CRP', 'C 反应蛋白', 'LAB_TEST', 48.00, 'DEPT-LAB-CENTER', '静脉血 2ml', NULL, NULL
    UNION ALL SELECT 2103, 'LAB-LIVER-KIDNEY', '肝肾功能', 'LAB_TEST', 96.00, 'DEPT-LAB-CENTER', '空腹静脉血', NULL, NULL
    UNION ALL SELECT 2104, 'LAB-URINE-RT', '尿常规', 'LAB_TEST', 22.00, 'DEPT-LAB-CENTER', '清洁中段尿', NULL, NULL
    UNION ALL SELECT 2201, 'TRT-NEB', '雾化吸入', 'TREATMENT', 36.00, 'DEPT-TREAT', NULL, '呼吸道', '核对医嘱后执行雾化并记录药液批号'
    UNION ALL SELECT 2202, 'TRT-INJECTION', '肌肉注射', 'TREATMENT', 18.00, 'DEPT-TREAT', NULL, '上臂/臀部', '执行前核对药品、剂量和过敏史'
    UNION ALL SELECT 2203, 'TRT-DRESSING', '清创换药', 'TREATMENT', 65.00, 'DEPT-TREAT', NULL, '创面', '记录创面情况、材料和患者反应'
    UNION ALL SELECT 2204, 'TRT-NURSING', '门诊护理观察', 'TREATMENT', 25.00, 'DEPT-TREAT', NULL, '全身', '记录生命体征和观察结果'
) seed
JOIN department d ON d.code = seed.dept_code
WHERE NOT EXISTS (SELECT 1 FROM medical_item existing WHERE existing.id = seed.id OR existing.item_code = seed.item_code);

INSERT INTO prescription_template (id, template_code, name, scope, department_id, doctor_profile_id, description, status,
                                   created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.template_code, seed.name, seed.scope, d.id, NULL, seed.description, 'ENABLED',
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 3001 AS id, 'TPL-RESP-COUGH' AS template_code, '急性咳嗽对症处方' AS name, 'DEPARTMENT' AS scope, 'DEPT-RESP' AS dept_code, '呼吸内科咳嗽患者常用对症用药模板' AS description
    UNION ALL SELECT 3002, 'TPL-CARD-HTN', '高血压随访处方', 'DEPARTMENT', 'DEPT-CARD', '心血管内科高血压稳定期续方模板'
    UNION ALL SELECT 3003, 'TPL-DIG-GERD', '反流性食管炎处方', 'DEPARTMENT', 'DEPT-DIG', '消化内科反酸烧心常用处方模板'
    UNION ALL SELECT 3004, 'TPL-PEDS-FEVER', '儿童发热退热处方', 'DEPARTMENT', 'DEPT-PEDS', '儿科发热退热和补液指导模板'
    UNION ALL SELECT 3005, 'TPL-DERM-URTICARIA', '荨麻疹处方', 'DEPARTMENT', 'DEPT-DERM', '皮肤科过敏性皮疹常用处方模板'
    UNION ALL SELECT 3006, 'TPL-ENT-RHINITIS', '过敏性鼻炎处方', 'DEPARTMENT', 'DEPT-ENT', '耳鼻喉科鼻炎常用处方模板'
) seed
JOIN department d ON d.code = seed.dept_code
WHERE NOT EXISTS (SELECT 1 FROM prescription_template existing WHERE existing.id = seed.id OR existing.template_code = seed.template_code);

INSERT INTO prescription_template_item (template_id, medicine_id, medicine_code, medicine_name, specification, dosage_form,
                                        unit_price, quantity, unit, dosage, frequency, usage_method, days, sort_order,
                                        created_at, updated_at, created_by, updated_by, version)
SELECT t.id, m.id, m.medicine_code, m.generic_name, m.specification, m.dosage_form, m.price,
       seed.quantity, m.unit, seed.dosage, seed.frequency, seed.usage_method, seed.days, seed.sort_order,
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'TPL-RESP-COUGH' AS template_code, 'MED-RESP-001' AS medicine_code, 1.00 AS quantity, '10ml' AS dosage, '每日三次' AS frequency, '口服' AS usage_method, 5 AS days, 1 AS sort_order
    UNION ALL SELECT 'TPL-RESP-COUGH', 'MED-COM-002', 1.00, '1粒', '必要时', '口服', 3, 2
    UNION ALL SELECT 'TPL-CARD-HTN', 'MED-CARD-001', 2.00, '5mg', '每日一次', '口服', 14, 1
    UNION ALL SELECT 'TPL-CARD-HTN', 'MED-CARD-002', 1.00, '12.5mg', '每日两次', '口服', 14, 2
    UNION ALL SELECT 'TPL-DIG-GERD', 'MED-DIG-001', 1.00, '20mg', '每日一次', '口服', 14, 1
    UNION ALL SELECT 'TPL-DIG-GERD', 'MED-DIG-002', 1.00, '1袋', '每日三次', '口服', 3, 2
    UNION ALL SELECT 'TPL-PEDS-FEVER', 'MED-PEDS-001', 1.00, '按体重', '必要时', '口服', 3, 1
    UNION ALL SELECT 'TPL-PEDS-FEVER', 'MED-COM-003', 1.00, '1袋', '少量多次', '口服', 2, 2
    UNION ALL SELECT 'TPL-DERM-URTICARIA', 'MED-DERM-001', 1.00, '10mg', '每晚一次', '口服', 5, 1
    UNION ALL SELECT 'TPL-DERM-URTICARIA', 'MED-DERM-002', 1.00, '外用', '每日多次', '外用', 5, 2
    UNION ALL SELECT 'TPL-ENT-RHINITIS', 'MED-ENT-001', 1.00, '每侧鼻孔1喷', '每日一次', '鼻喷', 7, 1
    UNION ALL SELECT 'TPL-ENT-RHINITIS', 'MED-ENT-002', 1.00, '1片', '每日三次', '含服', 5, 2
) seed
JOIN prescription_template t ON t.template_code = seed.template_code
JOIN medicine_catalog m ON m.medicine_code = seed.medicine_code
WHERE NOT EXISTS (
    SELECT 1 FROM prescription_template_item existing
    WHERE existing.template_id = t.id AND existing.medicine_code = m.medicine_code
);

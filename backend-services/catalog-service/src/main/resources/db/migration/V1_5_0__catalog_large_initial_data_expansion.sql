USE his_catalog;

INSERT INTO staff_profile (id, staff_no, name, staff_role, department_id, department_name, title, phone, status,
                           auth_account_id, account_binding_status, tenant, created_at, updated_at,
                           created_by, updated_by, version)
SELECT seed.id, seed.staff_no, seed.name, seed.staff_role, d.id, d.name, seed.title, seed.phone, 'ACTIVE',
       seed.auth_account_id, 'BOUND', 'default', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 121 AS id, 'DOC-RESP-002' AS staff_no, '陈知远' AS name, 'DOCTOR' AS staff_role, 'DEPT-RESP' AS dept_code, '副主任医师' AS title, '13910000121' AS phone, 100121 AS auth_account_id
    UNION ALL SELECT 122, 'DOC-CARD-002', '罗安琪', 'DOCTOR', 'DEPT-CARD', '主治医师', '13910000122', 100122
    UNION ALL SELECT 123, 'DOC-DIG-002', '秦牧', 'DOCTOR', 'DEPT-DIG', '副主任医师', '13910000123', 100123
    UNION ALL SELECT 124, 'DOC-PEDS-002', '陆嘉宁', 'DOCTOR', 'DEPT-PEDS', '主治医师', '13910000124', 100124
    UNION ALL SELECT 125, 'DOC-DERM-002', '高岚', 'DOCTOR', 'DEPT-DERM', '副主任医师', '13910000125', 100125
    UNION ALL SELECT 126, 'DOC-ENT-002', '冯越', 'DOCTOR', 'DEPT-ENT', '副主任医师', '13910000126', 100126
    UNION ALL SELECT 221, 'RAD-002', '刘衡', 'MEDICAL_TECHNICIAN', 'DEPT-RAD', '超声医师', '13910000221', 100127
    UNION ALL SELECT 222, 'LAB-002', '胡青', 'MEDICAL_TECHNICIAN', 'DEPT-LAB-CENTER', '主管技师', '13910000222', 100128
    UNION ALL SELECT 321, 'PHA-002', '马宁', 'PHARMACIST', 'DEPT-PHARMACY', '药师', '13910000321', 100129
    UNION ALL SELECT 421, 'CAS-002', '杨帆', 'CASHIER', 'DEPT-CASHIER', '收费组长', '13910000421', 100130
    UNION ALL SELECT 521, 'TRT-002', '刘护士', 'TREATMENT_OPERATOR', 'DEPT-TREAT', '护师', '13910000521', 100131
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
    SELECT 121 AS id, 'DOC-RESP-002' AS staff_no, '肺部感染、慢性咳嗽、睡眠呼吸障碍' AS specialty, '擅长呼吸感染随访、慢性咳嗽和肺功能评估。' AS introduction, 32.00 AS registration_fee, 34 AS consultation_capacity
    UNION ALL SELECT 122, 'DOC-CARD-002', '高血压、心律失常、胸闷评估', '擅长心血管慢病管理和心悸胸闷初筛。', 32.00, 32
    UNION ALL SELECT 123, 'DOC-DIG-002', '胃炎、胃食管反流、腹泻', '擅长胃肠道常见症状评估和用药管理。', 30.00, 34
    UNION ALL SELECT 124, 'DOC-PEDS-002', '儿童呼吸感染、腹泻、过敏', '擅长儿童常见病和家庭护理指导。', 28.00, 30
    UNION ALL SELECT 125, 'DOC-DERM-002', '皮炎、湿疹、真菌感染', '擅长过敏性和感染性皮肤病门诊诊疗。', 28.00, 30
    UNION ALL SELECT 126, 'DOC-ENT-002', '鼻窦炎、咽喉炎、耳鸣', '擅长鼻咽喉常见病和慢病复诊。', 28.00, 30
) seed
JOIN staff_profile s ON s.staff_no = seed.staff_no
WHERE NOT EXISTS (SELECT 1 FROM doctor_profile existing WHERE existing.id = seed.id OR existing.staff_id = s.id);

INSERT INTO doctor_schedule (doctor_profile_id, staff_id, doctor_name, department_id, department_name,
                             schedule_date, time_slot, total_quota, remaining_quota, registration_fee, status, source,
                             created_at, updated_at, created_by, updated_by, version)
SELECT dp.id, s.id, s.name, s.department_id, s.department_name,
       days.schedule_date, slots.time_slot,
       CASE WHEN slots.time_slot = 'MORNING' THEN 28 ELSE 22 END,
       CASE WHEN slots.time_slot = 'MORNING' THEN 18 ELSE 14 END,
       dp.registration_fee, 'OPEN', 'INITIAL_DATA', NOW(6), NOW(6), 'system', 'system', 0
FROM doctor_profile dp
JOIN staff_profile s ON s.id = dp.staff_id
JOIN (
    SELECT '2026-06-30' AS schedule_date
    UNION ALL SELECT '2026-07-01'
    UNION ALL SELECT '2026-07-02'
    UNION ALL SELECT '2026-07-03'
    UNION ALL SELECT '2026-07-04'
    UNION ALL SELECT '2026-07-05'
    UNION ALL SELECT '2026-07-06'
) days
JOIN (
    SELECT 'MORNING' AS time_slot UNION ALL SELECT 'AFTERNOON'
) slots
WHERE s.staff_no IN ('DOC-RESP-002', 'DOC-CARD-002', 'DOC-DIG-002', 'DOC-PEDS-002', 'DOC-DERM-002', 'DOC-ENT-002')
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
    SELECT 1021 AS id, 'MED-RESP-004' AS medicine_code, '复方甲氧那明胶囊' AS generic_name, '阿斯美' AS trade_name, '60粒/瓶' AS specification, '胶囊剂' AS dosage_form, '瓶' AS unit, 46.00 AS price, '瓶' AS stock_unit
    UNION ALL SELECT 1022, 'MED-RESP-005', '乙酰半胱氨酸颗粒', '富露施', '0.2g*10袋', '颗粒剂', '盒', 34.50, '盒'
    UNION ALL SELECT 1023, 'MED-CARD-003', '缬沙坦胶囊', '代文', '80mg*7粒', '胶囊剂', '盒', 36.20, '盒'
    UNION ALL SELECT 1024, 'MED-CARD-004', '硝酸甘油片', '硝酸甘油片', '0.5mg*100片', '片剂', '瓶', 15.00, '瓶'
    UNION ALL SELECT 1025, 'MED-DIG-003', '铝碳酸镁咀嚼片', '达喜', '0.5g*20片', '片剂', '盒', 25.80, '盒'
    UNION ALL SELECT 1026, 'MED-DIG-004', '双歧杆菌三联活菌胶囊', '培菲康', '0.21g*24粒', '胶囊剂', '盒', 38.00, '盒'
    UNION ALL SELECT 1027, 'MED-PEDS-002', '小儿豉翘清热颗粒', '同贝', '2g*9袋', '颗粒剂', '盒', 29.80, '盒'
    UNION ALL SELECT 1028, 'MED-PEDS-003', '枯草杆菌二联活菌颗粒', '妈咪爱', '1g*10袋', '颗粒剂', '盒', 33.50, '盒'
    UNION ALL SELECT 1029, 'MED-DERM-003', '糠酸莫米松乳膏', '艾洛松', '10g/支', '乳膏剂', '支', 18.00, '支'
    UNION ALL SELECT 1030, 'MED-DERM-004', '夫西地酸乳膏', '立思丁', '15g/支', '乳膏剂', '支', 42.00, '支'
    UNION ALL SELECT 1031, 'MED-ENT-003', '桉柠蒎肠溶软胶囊', '切诺', '0.3g*18粒', '胶囊剂', '盒', 48.00, '盒'
    UNION ALL SELECT 1032, 'MED-ENT-004', '莫匹罗星软膏', '百多邦', '10g/支', '软膏剂', '支', 23.50, '支'
    UNION ALL SELECT 1033, 'MED-COM-004', '左氧氟沙星片', '可乐必妥', '0.5g*4片', '片剂', '盒', 36.80, '盒'
    UNION ALL SELECT 1034, 'MED-COM-005', '氯化钠注射液', '生理盐水', '100ml/瓶', '注射液', '瓶', 5.20, '瓶'
    UNION ALL SELECT 1035, 'MED-COM-006', '碘伏消毒液', '碘伏', '100ml/瓶', '外用液体', '瓶', 8.50, '瓶'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medicine_catalog existing WHERE existing.id = seed.id OR existing.medicine_code = seed.medicine_code);

INSERT INTO medical_item (id, item_code, name, item_type, price, execution_department_id, execution_department_name,
                          sample_requirement, body_part, treatment_instruction, status,
                          created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.item_code, seed.name, seed.item_type, seed.price, d.id, d.name, seed.sample_requirement,
       seed.body_part, seed.treatment_instruction, 'ENABLED', NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 2301 AS id, 'EXAM-CHEST-LOWDOSE-CT' AS item_code, '胸部低剂量CT' AS name, 'EXAMINATION' AS item_type, 320.00 AS price, 'DEPT-RAD' AS dept_code, NULL AS sample_requirement, '胸部' AS body_part, NULL AS treatment_instruction
    UNION ALL SELECT 2302, 'EXAM-THYROID-US', '甲状腺超声', 'EXAMINATION', 130.00, 'DEPT-RAD', NULL, '甲状腺', NULL
    UNION ALL SELECT 2303, 'EXAM-CAROTID-US', '颈动脉超声', 'EXAMINATION', 160.00, 'DEPT-RAD', NULL, '颈部血管', NULL
    UNION ALL SELECT 2304, 'LAB-ELECTROLYTE', '电解质', 'LAB_TEST', 42.00, 'DEPT-LAB-CENTER', '静脉血 2ml', NULL, NULL
    UNION ALL SELECT 2305, 'LAB-GLUCOSE', '空腹血糖', 'LAB_TEST', 12.00, 'DEPT-LAB-CENTER', '空腹静脉血', NULL, NULL
    UNION ALL SELECT 2306, 'LAB-LIPID', '血脂四项', 'LAB_TEST', 58.00, 'DEPT-LAB-CENTER', '空腹静脉血', NULL, NULL
    UNION ALL SELECT 2307, 'LAB-URINE-CULTURE', '尿培养', 'LAB_TEST', 88.00, 'DEPT-LAB-CENTER', '清洁中段尿', NULL, NULL
    UNION ALL SELECT 2308, 'TRT-WOUND-DEBRIDE', '小创面清创', 'TREATMENT', 78.00, 'DEPT-TREAT', NULL, '创面', '评估创面后清创、消毒、包扎并记录材料'
    UNION ALL SELECT 2309, 'TRT-IV-OBSERVE', '静脉输液观察', 'TREATMENT', 45.00, 'DEPT-TREAT', NULL, '上肢静脉', '执行前核对过敏史和输液医嘱，记录滴速及反应'
    UNION ALL SELECT 2310, 'TRT-EAR-DRESSING', '耳鼻喉局部处置', 'TREATMENT', 55.00, 'DEPT-TREAT', NULL, '耳鼻喉', '按医嘱完成局部处理并观察出血、疼痛'
) seed
JOIN department d ON d.code = seed.dept_code
WHERE NOT EXISTS (SELECT 1 FROM medical_item existing WHERE existing.id = seed.id OR existing.item_code = seed.item_code);

INSERT INTO prescription_template (id, template_code, name, scope, department_id, doctor_profile_id, description, status,
                                   created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.template_code, seed.name, 'DEPARTMENT', d.id, NULL, seed.description, 'ENABLED',
       NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 3011 AS id, 'TPL-RESP-BRONCHITIS' AS template_code, '急性支气管炎处方' AS name, 'DEPT-RESP' AS dept_code, '呼吸内科急性咳嗽咳痰常用处方模板' AS description
    UNION ALL SELECT 3012, 'TPL-CARD-BP-FOLLOW', '血压随访处方', 'DEPT-CARD', '心血管内科血压随访和生活方式指导模板'
    UNION ALL SELECT 3013, 'TPL-DIG-GASTRITIS', '急性胃炎处方', 'DEPT-DIG', '消化内科胃痛反酸常用处方模板'
    UNION ALL SELECT 3014, 'TPL-PEDS-DIARRHEA', '儿童腹泻处方', 'DEPT-PEDS', '儿科腹泻补液和益生菌用药模板'
    UNION ALL SELECT 3015, 'TPL-DERM-ECZEMA', '湿疹皮炎处方', 'DEPT-DERM', '皮肤科湿疹皮炎外用药模板'
    UNION ALL SELECT 3016, 'TPL-ENT-SINUSITIS', '鼻窦炎处方', 'DEPT-ENT', '耳鼻喉科鼻窦炎和鼻塞常用处方模板'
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
    SELECT 'TPL-RESP-BRONCHITIS' AS template_code, 'MED-RESP-004' AS medicine_code, 1.00 AS quantity, '2粒' AS dosage, '每日三次' AS frequency, '口服' AS usage_method, 5 AS days, 1 AS sort_order
    UNION ALL SELECT 'TPL-RESP-BRONCHITIS', 'MED-RESP-005', 1.00, '1袋', '每日三次', '冲服', 5, 2
    UNION ALL SELECT 'TPL-CARD-BP-FOLLOW', 'MED-CARD-003', 2.00, '80mg', '每日一次', '口服', 14, 1
    UNION ALL SELECT 'TPL-CARD-BP-FOLLOW', 'MED-CARD-004', 1.00, '0.5mg', '必要时', '舌下含服', 1, 2
    UNION ALL SELECT 'TPL-DIG-GASTRITIS', 'MED-DIG-003', 1.00, '1片', '每日三次', '咀嚼', 7, 1
    UNION ALL SELECT 'TPL-DIG-GASTRITIS', 'MED-DIG-001', 1.00, '20mg', '每日一次', '口服', 7, 2
    UNION ALL SELECT 'TPL-PEDS-DIARRHEA', 'MED-PEDS-003', 1.00, '1袋', '每日两次', '冲服', 5, 1
    UNION ALL SELECT 'TPL-PEDS-DIARRHEA', 'MED-COM-003', 1.00, '1袋', '少量多次', '口服', 2, 2
    UNION ALL SELECT 'TPL-DERM-ECZEMA', 'MED-DERM-003', 1.00, '薄涂', '每日一次', '外用', 5, 1
    UNION ALL SELECT 'TPL-DERM-ECZEMA', 'MED-DERM-001', 1.00, '10mg', '每晚一次', '口服', 5, 2
    UNION ALL SELECT 'TPL-ENT-SINUSITIS', 'MED-ENT-003', 1.00, '0.3g', '每日三次', '口服', 7, 1
    UNION ALL SELECT 'TPL-ENT-SINUSITIS', 'MED-ENT-001', 1.00, '每侧鼻孔1喷', '每日一次', '鼻喷', 7, 2
) seed
JOIN prescription_template t ON t.template_code = seed.template_code
JOIN medicine_catalog m ON m.medicine_code = seed.medicine_code
WHERE NOT EXISTS (
    SELECT 1 FROM prescription_template_item existing
    WHERE existing.template_id = t.id AND existing.medicine_code = m.medicine_code
);

INSERT INTO schedule_suggestion_draft (id, draft_no, department_id, department_name, start_date, end_date, status,
                                       ai_record_id, constraints_json, created_by_staff_id, applied_by_staff_id,
                                       applied_at, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.draft_no, d.id, d.name, seed.start_date, seed.end_date, seed.status,
       seed.ai_record_id, seed.constraints_json, seed.created_by_staff_id, seed.applied_by_staff_id,
       seed.applied_at, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 91001 AS id, 'SSD202606230001' AS draft_no, 'DEPT-RESP' AS dept_code, '2026-07-07' AS start_date, '2026-07-13' AS end_date, 'READY_FOR_REVIEW' AS status, 9307 AS ai_record_id, '{"target":"workload_balance","holidayPolicy":"keep_one_senior_doctor"}' AS constraints_json, 421 AS created_by_staff_id, NULL AS applied_by_staff_id, NULL AS applied_at
    UNION ALL SELECT 91002, 'SSD202606230002', 'DEPT-CARD', '2026-07-07', '2026-07-13', 'PARTIALLY_APPLIED', 9308, '{"target":"chest_pain_capacity","morningPriority":true}', 421, 421, '2026-06-23 10:30:00'
) seed
JOIN department d ON d.code = seed.dept_code
WHERE NOT EXISTS (SELECT 1 FROM schedule_suggestion_draft existing WHERE existing.id = seed.id OR existing.draft_no = seed.draft_no);

INSERT INTO schedule_suggestion_item (id, draft_id, doctor_profile_id, staff_id, doctor_name, department_id,
                                      department_name, schedule_date, time_slot, total_quota, registration_fee,
                                      applied_schedule_id, item_status, conflict_reason, ai_reason,
                                      created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, draft.id, dp.id, s.id, s.name, s.department_id, s.department_name, seed.schedule_date,
       seed.time_slot, seed.total_quota, dp.registration_fee, seed.applied_schedule_id, seed.item_status,
       seed.conflict_reason, seed.ai_reason, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 91101 AS id, 'SSD202606230001' AS draft_no, 'DOC-RESP-001' AS staff_no, '2026-07-07' AS schedule_date, 'MORNING' AS time_slot, 30 AS total_quota, NULL AS applied_schedule_id, 'PENDING' AS item_status, NULL AS conflict_reason, '近七日呼吸道就诊量上升，建议主任医师上午门诊。' AS ai_reason
    UNION ALL SELECT 91102, 'SSD202606230001', 'DOC-RESP-002', '2026-07-07', 'AFTERNOON', 24, NULL, 'PENDING', NULL, '下午保留慢性咳嗽复诊容量。'
    UNION ALL SELECT 91103, 'SSD202606230002', 'DOC-CARD-001', '2026-07-08', 'MORNING', 28, NULL, 'APPLIED', NULL, '胸痛高峰时段增加专家号源。'
    UNION ALL SELECT 91104, 'SSD202606230002', 'DOC-CARD-002', '2026-07-08', 'AFTERNOON', 24, NULL, 'CONFLICT', '同一医生已有院内会诊安排', '建议改为次日上午。'
) seed
JOIN schedule_suggestion_draft draft ON draft.draft_no = seed.draft_no
JOIN staff_profile s ON s.staff_no = seed.staff_no
JOIN doctor_profile dp ON dp.staff_id = s.id
WHERE NOT EXISTS (SELECT 1 FROM schedule_suggestion_item existing WHERE existing.id = seed.id);

INSERT INTO patient_profile (id, patient_no, real_name, gender, birth_date, phone, email, id_document_type,
                             id_document_no, address, emergency_contact_name, emergency_contact_phone,
                             status, profile_status, auth_account_id, auth_username, account_binding_status,
                             last_login_at, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.patient_no, seed.real_name, seed.gender, seed.birth_date, seed.phone, seed.email,
       'ID_CARD', seed.id_document_no, seed.address, seed.emergency_contact_name, seed.emergency_contact_phone,
       'ACTIVE', 'COMPLETE', seed.auth_account_id, seed.auth_username, 'BOUND',
       seed.last_login_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'P202606230011' AS patient_no, '严伟' AS real_name, 'MALE' AS gender, '1982-02-10' AS birth_date, '13920001011' AS phone, 'yanwei@example.com' AS email, '110101198202100111' AS id_document_no, '北京市朝阳区青年路 11 号' AS address, '严敏' AS emergency_contact_name, '13920002011' AS emergency_contact_phone, 100211 AS auth_account_id, 'patient_yan_wei' AS auth_username, '2026-06-23 08:10:00' AS last_login_at
    UNION ALL SELECT 1012, 'P202606230012', '李娜', 'FEMALE', '1990-06-18', '13920001012', 'lina@example.com', '110101199006180122', '北京市海淀区知春路 12 号', '李晨', '13920002012', 100212, 'patient_li_na', '2026-06-23 08:25:00'
    UNION ALL SELECT 1013, 'P202606230013', '张辉', 'MALE', '1975-12-03', '13920001013', 'zhanghui@example.com', '110101197512030133', '北京市西城区月坛南街 13 号', '张琳', '13920002013', 100213, 'patient_zhang_hui', '2026-06-23 09:05:00'
    UNION ALL SELECT 1014, 'P202606230014', '刘洋', 'FEMALE', '1998-08-28', '13920001014', 'liuyang@example.com', '110101199808280144', '北京市丰台区丰台路 14 号', '刘明', '13920002014', 100214, 'patient_liu_yang', '2026-06-23 09:40:00'
    UNION ALL SELECT 1015, 'P202606230015', '何军', 'MALE', '1966-04-16', '13920001015', 'hejun@example.com', '110101196604160155', '北京市东城区东四北大街 15 号', '何敏', '13920002015', 100215, 'patient_he_jun', '2026-06-23 10:00:00'
    UNION ALL SELECT 1016, 'P202606230016', '谢彤', 'FEMALE', '2018-09-09', '13920001016', 'xietong@example.com', '110101201809090166', '北京市石景山区八角路 16 号', '谢宁', '13920002016', 100216, 'patient_xie_tong', '2026-06-23 10:15:00'
    UNION ALL SELECT 1017, 'P202606230017', '谭悦', 'FEMALE', '1989-10-25', '13920001017', 'tanyue@example.com', '110101198910250177', '北京市通州区梨园 17 号', '谭立', '13920002017', 100217, 'patient_tan_yue', '2026-06-23 10:40:00'
    UNION ALL SELECT 1018, 'P202606230018', '郭林', 'MALE', '1993-05-07', '13920001018', 'guolin@example.com', '110101199305070188', '北京市昌平区立汤路 18 号', '郭芳', '13920002018', 100218, 'patient_guo_lin', '2026-06-23 11:00:00'
    UNION ALL SELECT 1019, 'P202606230019', '潘敏' AS real_name, 'FEMALE', '1980-01-31', '13920001019', 'panmin@example.com', '110101198001310199', '北京市顺义区双兴街 19 号', '潘涛', '13920002019', 100219, 'patient_pan_min', '2026-06-23 11:20:00'
    UNION ALL SELECT 1020, 'P202606230020', '宋可', 'MALE', '2002-03-14', '13920001020', 'songke@example.com', '110101200203140200', '北京市大兴区兴华路 20 号', '宋佳', '13920002020', 100220, 'patient_song_ke', NULL
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM patient_profile existing
    WHERE existing.id = seed.id OR existing.patient_no = seed.patient_no OR existing.phone = seed.phone
);

INSERT INTO pre_consultation_session (id, patient_id, session_no, status, chief_complaint, symptom_description,
    medical_history, visit_purpose, conversation_summary, prompt_version, ai_call_status, ai_record_id,
    rag_hit_summary, recommended_department_id, recommended_department_name, recommended_doctor_profile_id,
    recommended_doctor_staff_id, recommended_doctor_name, recommended_doctor_title, urgency,
    registration_id, visit_case_id, bound_registration_at, bound_visit_at, closed_at,
    created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.patient_id, seed.session_no, seed.status, seed.chief_complaint, seed.symptom_description,
       seed.medical_history, seed.visit_purpose, seed.conversation_summary, 'patient-preconsultation-v1',
       'SUCCEEDED', seed.ai_record_id, seed.rag_hit_summary, seed.department_id, seed.department_name,
       seed.doctor_profile_id, seed.doctor_staff_id, seed.doctor_name, seed.doctor_title, seed.urgency,
       seed.registration_id, seed.visit_case_id, seed.bound_registration_at, seed.bound_visit_at, seed.closed_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 1011 AS patient_id, 'PCS202606230011' AS session_no, 'BOUND_REGISTRATION' AS status, '咳嗽咳痰伴低热' AS chief_complaint, '咳嗽四天，黄色痰，夜间加重，最高体温 37.8 摄氏度。' AS symptom_description, '慢性咽炎史，无药物过敏。' AS medical_history, '门诊就诊' AS visit_purpose, '建议呼吸内科评估急性支气管炎，必要时完善胸片和血常规。' AS conversation_summary, 'AIR-SEED-TRIAGE-1011' AS ai_record_id, '咳嗽咳痰分诊知识命中' AS rag_hit_summary, 101 AS department_id, '呼吸内科' AS department_name, 121 AS doctor_profile_id, 121 AS doctor_staff_id, '陈知远' AS doctor_name, '副主任医师' AS doctor_title, 'MEDIUM' AS urgency, 1011 AS registration_id, 80101 AS visit_case_id, '2026-06-23 08:20:00' AS bound_registration_at, '2026-06-23 08:55:00' AS bound_visit_at, NULL AS closed_at
    UNION ALL SELECT 1012, 1012, 'PCS202606230012', 'BOUND_VISIT', '胸痛胸闷', '胸骨后压榨感 30 分钟，伴出汗，休息后缓解。', '高血压 5 年，父亲有冠心病史。', '门诊加急评估', '胸痛伴危险因素，建议心血管内科优先评估并完成心电图。', 'AIR-SEED-TRIAGE-1012', '胸痛急症分诊知识命中', 102, '心血管内科', 122, 122, '罗安琪', '主治医师', 'HIGH', 1012, 80102, '2026-06-23 08:35:00', '2026-06-23 09:10:00', NULL
    UNION ALL SELECT 1013, 1013, 'PCS202606230013', 'BOUND_VISIT', '反酸烧心腹胀', '餐后反酸一月，加重三天，夜间平卧明显。', '既往胃炎。', '门诊就诊', '建议消化内科评估胃食管反流或胃炎，考虑抑酸治疗。', 'AIR-SEED-TRIAGE-1013', '反酸腹痛分诊知识命中', 103, '消化内科', 123, 123, '秦牧', '副主任医师', 'LOW', 1013, 80103, '2026-06-23 09:15:00', '2026-06-23 09:50:00', NULL
    UNION ALL SELECT 1014, 1014, 'PCS202606230014', 'BOUND_VISIT', '皮疹瘙痒反复', '躯干和四肢红斑丘疹两周，夜间瘙痒明显。', '过敏性鼻炎史。', '门诊就诊', '建议皮肤科评估湿疹皮炎，注意外用药规范。', 'AIR-SEED-TRIAGE-1014', '湿疹皮炎知识命中', 105, '皮肤科', 125, 125, '高岚', '副主任医师', 'LOW', 1014, 80104, '2026-06-23 09:50:00', '2026-06-23 10:20:00', NULL
    UNION ALL SELECT 1015, 1015, 'PCS202606230015', 'CLOSED', '鼻塞头痛黄涕', '鼻塞十天，黄涕，面颊胀痛，嗅觉下降。', '慢性鼻炎。', '门诊就诊', '建议耳鼻喉科评估鼻窦炎，必要时局部治疗。', 'AIR-SEED-TRIAGE-1015', '鼻窦炎分诊知识命中', 106, '耳鼻喉科', 126, 126, '冯越', '副主任医师', 'MEDIUM', 1015, 80105, '2026-06-23 10:05:00', '2026-06-23 10:35:00', '2026-06-23 12:10:00'
    UNION ALL SELECT 1016, 1016, 'PCS202606230016', 'BOUND_VISIT', '儿童发热腹泻', '发热一天，腹泻三次，精神尚可。', '无特殊病史。', '儿科门诊', '建议儿科评估感染性腹泻和脱水风险，完善血常规。', 'AIR-SEED-TRIAGE-1016', '儿童腹泻脱水知识命中', 104, '儿科', 124, 124, '陆嘉宁', '主治医师', 'MEDIUM', 1016, 80106, '2026-06-23 10:20:00', '2026-06-23 10:50:00', NULL
    UNION ALL SELECT 1017, 1017, 'PCS202606230017', 'BOUND_REGISTRATION', '尿频尿痛', '尿频尿急两天，排尿烧灼感，无发热。', '既往尿路感染一次。', '门诊就诊', '建议消化内科暂代分诊后完善尿常规，并根据结果转诊或处理。', 'AIR-SEED-TRIAGE-1017', '尿路感染知识命中', 103, '消化内科', 123, 123, '秦牧', '副主任医师', 'LOW', 1017, 80107, '2026-06-23 10:45:00', NULL, NULL
    UNION ALL SELECT 1018, 1018, 'PCS202606230018', 'BOUND_VISIT', '头痛伴血压升高', '头痛三天，测血压 160/96mmHg，无肢体无力。', '高血压未规律服药。', '门诊就诊', '建议心血管内科评估血压控制和危险信号。', 'AIR-SEED-TRIAGE-1018', '高血压头痛分诊知识命中', 102, '心血管内科', 122, 122, '罗安琪', '主治医师', 'MEDIUM', 1018, 80108, '2026-06-23 11:05:00', '2026-06-23 11:35:00', NULL
    UNION ALL SELECT 1019, 1019, 'PCS202606230019', 'BOUND_VISIT', '小腿擦伤换药', '骑车摔倒后小腿擦伤两天，局部渗液。', '无糖尿病史。', '门诊处置', '建议皮肤科或处置室评估创面并换药。', 'AIR-SEED-TRIAGE-1019', '创面处理知识命中', 105, '皮肤科', 125, 125, '高岚', '副主任医师', 'LOW', 1019, 80109, '2026-06-23 11:25:00', '2026-06-23 11:55:00', NULL
    UNION ALL SELECT 1020, 1020, 'PCS202606230020', 'TRIAGE_COMPLETED', '咽痛鼻塞', '咽痛两天，鼻塞流涕，无发热。', '无特殊病史。', '门诊就诊', '建议耳鼻喉科普通门诊，完成挂号缴费后候诊。', 'AIR-SEED-TRIAGE-1020', '咽痛鼻塞分诊知识命中', 106, '耳鼻喉科', 126, 126, '冯越', '副主任医师', 'LOW', 1020, NULL, NULL, NULL, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM pre_consultation_session existing WHERE existing.id = seed.id OR existing.session_no = seed.session_no);

INSERT INTO pre_consultation_message (session_id, role, content, turn_no, prompt_version, ai_record_id, rag_hit_summary,
    created_at, updated_at, created_by, updated_by, version)
SELECT pcs.id, msg.role, msg.content, msg.turn_no, 'patient-preconsultation-v1',
       CASE WHEN msg.role = 'AI' THEN pcs.ai_record_id ELSE NULL END,
       CASE WHEN msg.role = 'AI' THEN pcs.rag_hit_summary ELSE NULL END,
       NOW(), NOW(), 'system', 'system', 0
FROM pre_consultation_session pcs
JOIN (
    SELECT 'PCS202606230011' AS session_no, 'PATIENT' AS role, '咳嗽有黄痰，晚上更重。' AS content, 1 AS turn_no
    UNION ALL SELECT 'PCS202606230011', 'AI', '已记录咳嗽咳痰和低热，建议呼吸内科评估感染程度。', 2
    UNION ALL SELECT 'PCS202606230012', 'PATIENT', '胸口压着疼，出汗。', 1
    UNION ALL SELECT 'PCS202606230012', 'AI', '胸痛伴出汗和高血压史，请优先心血管内科评估。', 2
    UNION ALL SELECT 'PCS202606230013', 'PATIENT', '吃完饭反酸烧心。', 1
    UNION ALL SELECT 'PCS202606230013', 'AI', '建议消化内科评估反流和胃炎，避免自行长期用药。', 2
    UNION ALL SELECT 'PCS202606230014', 'PATIENT', '身上反复起红疹，很痒。', 1
    UNION ALL SELECT 'PCS202606230014', 'AI', '建议皮肤科评估湿疹皮炎并规范外用药。', 2
    UNION ALL SELECT 'PCS202606230015', 'PATIENT', '鼻塞黄涕，脸胀痛。', 1
    UNION ALL SELECT 'PCS202606230015', 'AI', '建议耳鼻喉科评估鼻窦炎。', 2
    UNION ALL SELECT 'PCS202606230016', 'PATIENT', '孩子发烧还腹泻。', 1
    UNION ALL SELECT 'PCS202606230016', 'AI', '需关注脱水风险，建议儿科评估。', 2
    UNION ALL SELECT 'PCS202606230017', 'PATIENT', '尿频尿痛，没有发烧。', 1
    UNION ALL SELECT 'PCS202606230017', 'AI', '建议完善尿常规，若发热腰痛需尽快就医。', 2
    UNION ALL SELECT 'PCS202606230018', 'PATIENT', '头痛，血压高。', 1
    UNION ALL SELECT 'PCS202606230018', 'AI', '建议心血管内科评估血压控制，若出现肢体无力需急诊。', 2
    UNION ALL SELECT 'PCS202606230019', 'PATIENT', '小腿擦伤需要换药。', 1
    UNION ALL SELECT 'PCS202606230019', 'AI', '建议评估创面感染风险并完成清创换药。', 2
    UNION ALL SELECT 'PCS202606230020', 'PATIENT', '咽痛鼻塞两天。', 1
    UNION ALL SELECT 'PCS202606230020', 'AI', '建议耳鼻喉科普通门诊，关注发热和呼吸困难。', 2
) msg ON msg.session_no = pcs.session_no
WHERE NOT EXISTS (
    SELECT 1 FROM pre_consultation_message existing
    WHERE existing.session_id = pcs.id AND existing.turn_no = msg.turn_no
);

INSERT INTO triage_result (session_id, patient_id, department_id, department_name, department_reason,
    doctor_snapshots_json, recommendation_reason, urgency, suggested_visit_type, summary, ai_record_id,
    ai_call_status, prompt_version, rag_hit_summary, degraded_reason, created_at, updated_at, created_by, updated_by, version)
SELECT pcs.id, pcs.patient_id, pcs.recommended_department_id, pcs.recommended_department_name,
       CONCAT('主诉和伴随症状匹配', pcs.recommended_department_name, '门诊范围。'),
       CONCAT('[{"doctorProfileId":', pcs.recommended_doctor_profile_id, ',"doctorName":"', pcs.recommended_doctor_name, '","title":"', pcs.recommended_doctor_title, '"}]'),
       pcs.conversation_summary, pcs.urgency, '普通门诊', pcs.conversation_summary, pcs.ai_record_id,
       'SUCCEEDED', pcs.prompt_version, pcs.rag_hit_summary, NULL, NOW(), NOW(), 'system', 'system', 0
FROM pre_consultation_session pcs
WHERE pcs.session_no LIKE 'PCS202606230%'
  AND NOT EXISTS (SELECT 1 FROM triage_result existing WHERE existing.session_id = pcs.id);

INSERT INTO pre_consultation_binding (id, session_id, patient_id, registration_id, visit_case_id, target_type,
                                      bound_at, bound_by_service, created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, pcs.id, pcs.patient_id, seed.registration_id, seed.visit_case_id, seed.target_type,
       seed.bound_at, seed.bound_by_service, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'PCS202606230011' AS session_no, 1011 AS registration_id, NULL AS visit_case_id, 'REGISTRATION' AS target_type, '2026-06-23 08:20:00' AS bound_at, 'registration-service' AS bound_by_service
    UNION ALL SELECT 1012, 'PCS202606230012', NULL, 80102, 'VISIT_CASE', '2026-06-23 09:10:00', 'outpatient-service'
    UNION ALL SELECT 1013, 'PCS202606230013', NULL, 80103, 'VISIT_CASE', '2026-06-23 09:50:00', 'outpatient-service'
    UNION ALL SELECT 1014, 'PCS202606230014', NULL, 80104, 'VISIT_CASE', '2026-06-23 10:20:00', 'outpatient-service'
    UNION ALL SELECT 1015, 'PCS202606230015', NULL, 80105, 'VISIT_CASE', '2026-06-23 10:35:00', 'outpatient-service'
    UNION ALL SELECT 1016, 'PCS202606230016', NULL, 80106, 'VISIT_CASE', '2026-06-23 10:50:00', 'outpatient-service'
    UNION ALL SELECT 1017, 'PCS202606230017', 1017, NULL, 'REGISTRATION', '2026-06-23 10:45:00', 'registration-service'
    UNION ALL SELECT 1018, 'PCS202606230018', NULL, 80108, 'VISIT_CASE', '2026-06-23 11:35:00', 'outpatient-service'
    UNION ALL SELECT 1019, 'PCS202606230019', NULL, 80109, 'VISIT_CASE', '2026-06-23 11:55:00', 'outpatient-service'
) seed
JOIN pre_consultation_session pcs ON pcs.session_no = seed.session_no
WHERE NOT EXISTS (SELECT 1 FROM pre_consultation_binding existing WHERE existing.id = seed.id);

UPDATE patient_profile
SET real_name = '张健康'
WHERE phone = '13800000000' AND real_name LIKE '%演示%';

UPDATE pre_consultation_session
SET status = 'TRIAGE_COMPLETED',
    prompt_version = 'patient-preconsultation-v1',
    ai_call_status = 'SUCCEEDED',
    ai_record_id = 'AIR-SEED-TRIAGE-0001',
    rag_hit_summary = '呼吸道症状分诊知识命中',
    ai_failure_reason = NULL
WHERE session_no = 'PCS202606170001';

UPDATE pre_consultation_message
SET prompt_version = 'patient-preconsultation-v1',
    ai_record_id = CASE WHEN role = 'AI' THEN 'AIR-SEED-TRIAGE-0001' ELSE ai_record_id END,
    rag_hit_summary = CASE WHEN role = 'AI' THEN '呼吸道症状分诊知识命中' ELSE rag_hit_summary END
WHERE session_id = 1;

UPDATE triage_result
SET recommendation_reason = '咳嗽伴低热，优先呼吸内科门诊评估',
    ai_record_id = 'AIR-SEED-TRIAGE-0001',
    ai_call_status = 'SUCCEEDED',
    prompt_version = 'patient-preconsultation-v1',
    rag_hit_summary = '呼吸道症状分诊知识命中',
    degraded_reason = NULL
WHERE session_id = 1;

INSERT INTO patient_profile (id, patient_no, real_name, gender, birth_date, phone, email, id_document_type,
                             id_document_no, address, emergency_contact_name, emergency_contact_phone,
                             status, profile_status, auth_account_id, auth_username, account_binding_status,
                             created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.patient_no, seed.real_name, seed.gender, seed.birth_date, seed.phone, seed.email,
       'ID_CARD', seed.id_document_no, seed.address, seed.emergency_contact_name, seed.emergency_contact_phone,
       'ACTIVE', 'COMPLETE', seed.auth_account_id, seed.auth_username, 'BOUND',
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'P202606220001' AS patient_no, '李明' AS real_name, 'MALE' AS gender, '1985-03-12' AS birth_date, '13920001001' AS phone, 'liming@example.com' AS email, '110101198503120011' AS id_document_no, '北京市朝阳区健康路 1 号' AS address, '李华' AS emergency_contact_name, '13920002001' AS emergency_contact_phone, 100201 AS auth_account_id, 'patient_li_ming' AS auth_username
    UNION ALL SELECT 1002, 'P202606220002', '王芳', 'FEMALE', '1992-07-08', '13920001002', 'wangfang@example.com', '110101199207080022', '北京市海淀区学院路 2 号', '王强', '13920002002', 100202, 'patient_wang_fang'
    UNION ALL SELECT 1003, 'P202606220003', '陈磊', 'MALE', '1978-11-23', '13920001003', 'chenlei@example.com', '110101197811230033', '北京市西城区复兴门 3 号', '陈敏', '13920002003', 100203, 'patient_chen_lei'
    UNION ALL SELECT 1004, 'P202606220004', '赵敏', 'FEMALE', '2001-01-15', '13920001004', 'zhaomin@example.com', '110101200101150044', '北京市丰台区南苑路 4 号', '赵宁', '13920002004', 100204, 'patient_zhao_min'
    UNION ALL SELECT 1005, 'P202606220005', '孙强', 'MALE', '1969-09-30', '13920001005', 'sunqiang@example.com', '110101196909300055', '北京市东城区东直门 5 号', '孙丽', '13920002005', 100205, 'patient_sun_qiang'
    UNION ALL SELECT 1006, 'P202606220006', '周雨', 'FEMALE', '2016-05-18', '13920001006', 'zhouyu@example.com', '110101201605180066', '北京市石景山区苹果园 6 号', '周建', '13920002006', 100206, 'patient_zhou_yu'
    UNION ALL SELECT 1007, 'P202606220007', '吴浩', 'MALE', '1988-12-02', '13920001007', 'wuhao@example.com', '110101198812020077', '北京市通州区运河路 7 号', '吴芳', '13920002007', 100207, 'patient_wu_hao'
    UNION ALL SELECT 1008, 'P202606220008', '徐洁', 'FEMALE', '1995-04-21', '13920001008', 'xujie@example.com', '110101199504210088', '北京市昌平区回龙观 8 号', '徐明', '13920002008', 100208, 'patient_xu_jie'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM patient_profile existing
    WHERE existing.id = seed.id OR existing.patient_no = seed.patient_no OR existing.phone = seed.phone
);

INSERT INTO pre_consultation_session (id, patient_id, session_no, status, chief_complaint, symptom_description,
    medical_history, visit_purpose, conversation_summary, prompt_version, ai_call_status, ai_record_id,
    rag_hit_summary, recommended_department_id, recommended_department_name, recommended_doctor_profile_id,
    recommended_doctor_staff_id, recommended_doctor_name, recommended_doctor_title, urgency,
    created_at, updated_at, created_by, updated_by, version)
SELECT seed.id, seed.patient_id, seed.session_no, 'TRIAGE_COMPLETED', seed.chief_complaint, seed.symptom_description,
       seed.medical_history, '门诊就诊', seed.conversation_summary, 'patient-preconsultation-v1', 'SUCCEEDED',
       seed.ai_record_id, seed.rag_hit_summary, seed.department_id, seed.department_name, seed.doctor_profile_id,
       seed.doctor_staff_id, seed.doctor_name, seed.doctor_title, seed.urgency,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 1001 AS patient_id, 'PCS202606220001' AS session_no, '咳嗽伴气短' AS chief_complaint, '咳嗽三天，活动后气短，无明显胸痛。' AS symptom_description, '既往季节性过敏性鼻炎。' AS medical_history, '建议呼吸内科评估，必要时完善血常规和胸片。' AS conversation_summary, 'AIR-SEED-TRIAGE-1001' AS ai_record_id, '呼吸道症状分诊知识命中' AS rag_hit_summary, 101 AS department_id, '呼吸内科' AS department_name, 101 AS doctor_profile_id, 101 AS doctor_staff_id, '林雨辰' AS doctor_name, '主任医师' AS doctor_title, 'MEDIUM' AS urgency
    UNION ALL SELECT 1002, 1002, 'PCS202606220002', '胸闷心悸', '胸闷半天，伴心悸，无晕厥。', '高血压病史 3 年。', '建议心血管内科评估并完善心电图。', 'AIR-SEED-TRIAGE-1002', '胸痛胸闷分诊知识命中', 102, '心血管内科', 102, 102, '周明远', '副主任医师', 'HIGH'
    UNION ALL SELECT 1003, 1003, 'PCS202606220003', '反酸腹痛', '餐后反酸、上腹痛一周。', '无消化道出血史。', '建议消化内科门诊评估。', 'AIR-SEED-TRIAGE-1003', '腹痛反酸分诊知识命中', 103, '消化内科', 103, 103, '韩清', '主治医师', 'LOW'
    UNION ALL SELECT 1004, 1004, 'PCS202606220004', '皮疹瘙痒', '四肢散在风团样皮疹，瘙痒明显。', '近期食用海鲜。', '建议皮肤科评估过敏性皮疹。', 'AIR-SEED-TRIAGE-1004', '皮疹分诊知识命中', 105, '皮肤科', 105, 105, '许静', '主治医师', 'LOW'
    UNION ALL SELECT 1005, 1005, 'PCS202606220005', '鼻塞咽痛', '鼻塞流涕五天，咽痛，无呼吸困难。', '慢性鼻炎史。', '建议耳鼻喉科门诊评估。', 'AIR-SEED-TRIAGE-1005', '耳鼻喉症状分诊知识命中', 106, '耳鼻喉科', 106, 106, '唐一鸣', '主治医师', 'LOW'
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
    SELECT 'PCS202606220001' AS session_no, 'PATIENT' AS role, '咳嗽三天，今天有点气短。' AS content, 1 AS turn_no
    UNION ALL SELECT 'PCS202606220001', 'AI', '已记录咳嗽和气短，建议呼吸内科就诊并关注发热、胸痛等红旗症状。', 2
    UNION ALL SELECT 'PCS202606220002', 'PATIENT', '胸口发闷，心跳有点快。', 1
    UNION ALL SELECT 'PCS202606220002', 'AI', '胸闷心悸伴高血压史，建议心血管内科尽快评估。', 2
    UNION ALL SELECT 'PCS202606220003', 'PATIENT', '饭后反酸，上腹痛。', 1
    UNION ALL SELECT 'PCS202606220003', 'AI', '建议消化内科评估胃食管反流或胃炎可能。', 2
    UNION ALL SELECT 'PCS202606220004', 'PATIENT', '身上起风团，很痒。', 1
    UNION ALL SELECT 'PCS202606220004', 'AI', '建议皮肤科评估，若出现呼吸困难需急诊。', 2
    UNION ALL SELECT 'PCS202606220005', 'PATIENT', '鼻塞咽痛五天。', 1
    UNION ALL SELECT 'PCS202606220005', 'AI', '建议耳鼻喉科评估鼻炎和咽喉炎。', 2
) msg ON msg.session_no = pcs.session_no
WHERE NOT EXISTS (
    SELECT 1 FROM pre_consultation_message existing
    WHERE existing.session_id = pcs.id AND existing.turn_no = msg.turn_no
);

INSERT INTO triage_result (session_id, patient_id, department_id, department_name, department_reason,
    doctor_snapshots_json, recommendation_reason, urgency, suggested_visit_type, summary, ai_record_id,
    ai_call_status, prompt_version, rag_hit_summary, degraded_reason, created_at, updated_at, created_by, updated_by, version)
SELECT pcs.id, pcs.patient_id, pcs.recommended_department_id, pcs.recommended_department_name,
       CONCAT('主诉匹配', pcs.recommended_department_name, '门诊范围。'),
       CONCAT('[{"doctorProfileId":', pcs.recommended_doctor_profile_id, ',"doctorName":"', pcs.recommended_doctor_name, '","title":"', pcs.recommended_doctor_title, '"}]'),
       pcs.conversation_summary, pcs.urgency, '普通门诊', pcs.conversation_summary, pcs.ai_record_id,
       'SUCCEEDED', pcs.prompt_version, pcs.rag_hit_summary, NULL, NOW(), NOW(), 'system', 'system', 0
FROM pre_consultation_session pcs
WHERE pcs.session_no LIKE 'PCS202606220%'
  AND NOT EXISTS (SELECT 1 FROM triage_result existing WHERE existing.session_id = pcs.id);

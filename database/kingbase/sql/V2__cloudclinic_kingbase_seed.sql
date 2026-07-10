INSERT INTO cloudclinic_kingbase.mh_kb_patient
    (patient_no, real_name, gender, birth_date, phone, id_document_no, address)
VALUES
    ('P20260704001', '林雨晨', 'FEMALE', DATE '1994-03-18', '13824000001', '110101199403180026', '沈阳市和平区云诊路 18 号'),
    ('P20260704002', '赵明轩', 'MALE', DATE '1988-11-02', '13824000002', '110101198811020033', '沈阳市浑南区健康街 66 号'),
    ('P20260704003', '陈思远', 'MALE', DATE '2001-06-09', '13824000003', '110101200106090019', '沈阳市铁西区智医路 9 号')
ON CONFLICT (patient_no) DO NOTHING;

INSERT INTO cloudclinic_kingbase.mh_kb_triage_session
    (session_no, patient_id, chief_complaint, symptom_description, recommended_department,
     recommended_doctor, urgency_level, ai_summary)
SELECT 'T20260704001', p.patient_id, '反复胸闷三天', '活动后胸闷明显，伴轻度气短，无明显发热。',
       '心内科', '陈医生', 'URGENT', '建议优先心内科就诊，完善心电图与心肌酶检查。'
FROM cloudclinic_kingbase.mh_kb_patient p
WHERE p.patient_no = 'P20260704001'
ON CONFLICT (session_no) DO NOTHING;

INSERT INTO cloudclinic_kingbase.mh_kb_triage_session
    (session_no, patient_id, chief_complaint, symptom_description, recommended_department,
     recommended_doctor, urgency_level, ai_summary)
SELECT 'T20260704002', p.patient_id, '餐后上腹部不适一周', '反酸、嗳气，夜间症状加重，既往胃炎病史。',
       '消化内科', '秦医生', 'NORMAL', '建议消化内科就诊，注意饮食记录并评估胃镜必要性。'
FROM cloudclinic_kingbase.mh_kb_patient p
WHERE p.patient_no = 'P20260704002'
ON CONFLICT (session_no) DO NOTHING;

INSERT INTO cloudclinic_kingbase.mh_kb_registration
    (registration_no, patient_id, triage_session_id, department_name, doctor_name,
     appointment_time, queue_no, registration_fee, status, payment_status, remark)
SELECT 'R20260704001', p.patient_id, t.triage_session_id, '心内科', '陈医生',
       TIMESTAMP '2026-07-04 09:30:00', 'A012', 25.00, 'REGISTERED', 'PAID', 'AI 分诊后自动推荐挂号'
FROM cloudclinic_kingbase.mh_kb_patient p
JOIN cloudclinic_kingbase.mh_kb_triage_session t ON t.patient_id = p.patient_id
WHERE p.patient_no = 'P20260704001'
ON CONFLICT (registration_no) DO NOTHING;

INSERT INTO cloudclinic_kingbase.mh_kb_registration
    (registration_no, patient_id, triage_session_id, department_name, doctor_name,
     appointment_time, queue_no, registration_fee, status, payment_status, remark)
SELECT 'R20260704002', p.patient_id, t.triage_session_id, '消化内科', '秦医生',
       TIMESTAMP '2026-07-04 10:10:00', 'B006', 18.00, 'WAIT_PAY', 'UNPAID', '窗口待缴费'
FROM cloudclinic_kingbase.mh_kb_patient p
JOIN cloudclinic_kingbase.mh_kb_triage_session t ON t.patient_id = p.patient_id
WHERE p.patient_no = 'P20260704002'
ON CONFLICT (registration_no) DO NOTHING;

INSERT INTO cloudclinic_kingbase.mh_kb_operation_audit
    (business_type, business_id, operation_type, operator_name, detail, trace_id)
VALUES
    ('KINGBASE_ADAPTATION', NULL, 'SEED_DATA', 'system', '初始化患者、预问诊和挂号演示数据', 'kb-seed-20260704');


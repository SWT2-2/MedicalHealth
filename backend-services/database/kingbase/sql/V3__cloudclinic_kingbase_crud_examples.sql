-- 查询：按患者姓名、手机号、科室、医生或挂号状态检索
SELECT r.registration_id,
       r.registration_no,
       p.real_name,
       p.phone,
       t.chief_complaint,
       t.recommended_department,
       r.department_name,
       r.doctor_name,
       r.appointment_time,
       r.queue_no,
       r.status,
       r.payment_status
FROM cloudclinic_kingbase.mh_kb_registration r
JOIN cloudclinic_kingbase.mh_kb_patient p ON p.patient_id = r.patient_id
LEFT JOIN cloudclinic_kingbase.mh_kb_triage_session t ON t.triage_session_id = r.triage_session_id
WHERE (p.real_name LIKE '%林%' OR p.phone LIKE '%13824000001%' OR r.department_name LIKE '%心内科%')
ORDER BY r.appointment_time DESC;

-- 新增：先创建患者档案，再创建预问诊会话和挂号记录
WITH new_patient AS (
    INSERT INTO cloudclinic_kingbase.mh_kb_patient
        (patient_no, real_name, gender, birth_date, phone, id_document_no, address)
    VALUES
        ('P20260704009', '王清和', 'MALE', DATE '1996-05-21', '13824000009', '110101199605210011', '沈阳市皇姑区云医路 21 号')
    RETURNING patient_id
),
new_triage AS (
    INSERT INTO cloudclinic_kingbase.mh_kb_triage_session
        (session_no, patient_id, chief_complaint, symptom_description, recommended_department, recommended_doctor, urgency_level, ai_summary)
    SELECT 'T20260704009', patient_id, '咽痛伴发热一天', '体温最高 38.2 摄氏度，伴咽痛和轻微咳嗽。',
           '耳鼻喉科', '冯医生', 'NORMAL', '建议耳鼻喉科就诊，关注体温变化和咽部体征。'
    FROM new_patient
    RETURNING triage_session_id, patient_id
)
INSERT INTO cloudclinic_kingbase.mh_kb_registration
    (registration_no, patient_id, triage_session_id, department_name, doctor_name, appointment_time, queue_no, registration_fee, status, payment_status, remark)
SELECT 'R20260704009', patient_id, triage_session_id, '耳鼻喉科', '冯医生',
       TIMESTAMP '2026-07-04 14:20:00', 'E018', 18.00, 'REGISTERED', 'PAID', '金仓适配演示新增记录'
FROM new_triage;

-- 修改：调整挂号状态、缴费状态和备注
UPDATE cloudclinic_kingbase.mh_kb_registration
SET status = 'CANCELLED',
    payment_status = 'REFUNDED',
    remark = '患者主动取消，已完成退费',
    updated_at = CURRENT_TIMESTAMP
WHERE registration_no = 'R20260704009';

-- 删除：删除测试挂号，同时保留患者档案和审计信息
DELETE FROM cloudclinic_kingbase.mh_kb_registration
WHERE registration_no = 'R20260704009';


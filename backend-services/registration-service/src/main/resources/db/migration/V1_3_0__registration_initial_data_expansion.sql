UPDATE registration
SET doctor_name = '王医生',
    department_name = '内科'
WHERE doctor_name LIKE '%演示%';

INSERT INTO registration (
    id, registration_no, patient_id, pre_consultation_session_id, schedule_id, department_id, department_name,
    doctor_profile_id, doctor_staff_id, doctor_name, doctor_title, appointment_date, time_slot, registration_fee,
    status, payment_status, charge_bill_id, queue_ticket_id, compensation_status, compensation_retry_count,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.registration_no, seed.patient_id, seed.pre_consultation_session_id, seed.schedule_id,
       seed.department_id, seed.department_name, seed.doctor_profile_id, seed.doctor_staff_id, seed.doctor_name,
       seed.doctor_title, seed.appointment_date, seed.time_slot, seed.registration_fee,
       seed.status, seed.payment_status, seed.charge_bill_id, seed.queue_ticket_id, 'NONE', 0,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'REG202606220001' AS registration_no, 1001 AS patient_id, 1001 AS pre_consultation_session_id, 10001 AS schedule_id, 101 AS department_id, '呼吸内科' AS department_name, 101 AS doctor_profile_id, 101 AS doctor_staff_id, '林雨辰' AS doctor_name, '主任医师' AS doctor_title, '2026-06-23' AS appointment_date, 'MORNING' AS time_slot, 30.00 AS registration_fee, 'WAITING' AS status, 'PAID' AS payment_status, 9001 AS charge_bill_id, 1001 AS queue_ticket_id
    UNION ALL SELECT 1002, 'REG202606220002', 1002, 1002, 10002, 102, '心血管内科', 102, 102, '周明远', '副主任医师', '2026-06-23', 'MORNING', 35.00, 'CALLED', 'PAID', 9002, 1002
    UNION ALL SELECT 1003, 'REG202606220003', 1003, 1003, 10003, 103, '消化内科', 103, 103, '韩清', '主治医师', '2026-06-23', 'AFTERNOON', 28.00, 'IN_CONSULTATION', 'PAID', 9003, 1003
    UNION ALL SELECT 1004, 'REG202606220004', 1004, 1004, 10004, 105, '皮肤科', 105, 105, '许静', '主治医师', '2026-06-24', 'MORNING', 25.00, 'WAITING_PAYMENT', 'UNPAID', 9004, NULL
    UNION ALL SELECT 1005, 'REG202606220005', 1005, 1005, 10005, 106, '耳鼻喉科', 106, 106, '唐一鸣', '主治医师', '2026-06-24', 'AFTERNOON', 25.00, 'WAITING', 'PAID', 9005, 1005
    UNION ALL SELECT 1006, 'REG202606220006', 1006, NULL, 10006, 104, '儿科', 104, 104, '叶欣然', '副主任医师', '2026-06-25', 'MORNING', 30.00, 'COMPLETED', 'PAID', 9006, 1006
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM registration existing
    WHERE existing.id = seed.id OR existing.registration_no = seed.registration_no
);

INSERT INTO queue_ticket (
    id, registration_id, patient_id, department_id, doctor_profile_id, appointment_date, queue_no, status,
    called_at, accepted_at, finished_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.registration_id, seed.patient_id, seed.department_id, seed.doctor_profile_id,
       seed.appointment_date, seed.queue_no, seed.status,
       CASE WHEN seed.status IN ('CALLED', 'IN_CONSULTATION', 'DONE') THEN '2026-06-22 08:30:00' ELSE NULL END,
       CASE WHEN seed.status IN ('IN_CONSULTATION', 'DONE') THEN '2026-06-22 08:40:00' ELSE NULL END,
       CASE WHEN seed.status = 'DONE' THEN '2026-06-22 08:55:00' ELSE NULL END,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 1001 AS registration_id, 1001 AS patient_id, 101 AS department_id, 101 AS doctor_profile_id, '2026-06-23' AS appointment_date, 1 AS queue_no, 'WAITING' AS status
    UNION ALL SELECT 1002, 1002, 1002, 102, 102, '2026-06-23', 1, 'CALLED'
    UNION ALL SELECT 1003, 1003, 1003, 103, 103, '2026-06-23', 2, 'IN_CONSULTATION'
    UNION ALL SELECT 1005, 1005, 1005, 106, 106, '2026-06-24', 1, 'WAITING'
    UNION ALL SELECT 1006, 1006, 1006, 104, 104, '2026-06-25', 1, 'DONE'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM queue_ticket existing
    WHERE existing.id = seed.id OR existing.registration_id = seed.registration_id
);

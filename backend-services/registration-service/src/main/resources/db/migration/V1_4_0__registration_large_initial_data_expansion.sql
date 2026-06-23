INSERT INTO registration (
    id, registration_no, patient_id, pre_consultation_session_id, schedule_id, department_id, department_name,
    doctor_profile_id, doctor_staff_id, doctor_name, doctor_title, appointment_date, time_slot, registration_fee,
    status, payment_status, charge_bill_id, queue_ticket_id, cancel_reason, cancelled_at,
    compensation_status, compensation_retry_count, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.registration_no, seed.patient_id, seed.pre_consultation_session_id, seed.schedule_id,
       seed.department_id, seed.department_name, seed.doctor_profile_id, seed.doctor_staff_id, seed.doctor_name,
       seed.doctor_title, seed.appointment_date, seed.time_slot, seed.registration_fee, seed.status,
       seed.payment_status, seed.charge_bill_id, seed.queue_ticket_id, seed.cancel_reason, seed.cancelled_at,
       'NONE', 0, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'REG202606230011' AS registration_no, 1011 AS patient_id, 1011 AS pre_consultation_session_id, 11011 AS schedule_id, 101 AS department_id, '呼吸内科' AS department_name, 121 AS doctor_profile_id, 121 AS doctor_staff_id, '陈知远' AS doctor_name, '副主任医师' AS doctor_title, '2026-06-23' AS appointment_date, 'MORNING' AS time_slot, 32.00 AS registration_fee, 'WAITING' AS status, 'PAID' AS payment_status, 9011 AS charge_bill_id, 1011 AS queue_ticket_id, NULL AS cancel_reason, NULL AS cancelled_at
    UNION ALL SELECT 1012, 'REG202606230012', 1012, 1012, 11012, 102, '心血管内科', 122, 122, '罗安琪', '主治医师', '2026-06-23', 'MORNING', 32.00, 'IN_CONSULTATION', 'PAID', 9012, 1012, NULL, NULL
    UNION ALL SELECT 1013, 'REG202606230013', 1013, 1013, 11013, 103, '消化内科', 123, 123, '秦牧', '副主任医师', '2026-06-23', 'AFTERNOON', 30.00, 'COMPLETED', 'PAID', 9013, 1013, NULL, NULL
    UNION ALL SELECT 1014, 'REG202606230014', 1014, 1014, 11014, 105, '皮肤科', 125, 125, '高岚', '副主任医师', '2026-06-23', 'AFTERNOON', 28.00, 'COMPLETED', 'PAID', 9014, 1014, NULL, NULL
    UNION ALL SELECT 1015, 'REG202606230015', 1015, 1015, 11015, 106, '耳鼻喉科', 126, 126, '冯越', '副主任医师', '2026-06-23', 'AFTERNOON', 28.00, 'COMPLETED', 'PAID', 9015, 1015, NULL, NULL
    UNION ALL SELECT 1016, 'REG202606230016', 1016, 1016, 11016, 104, '儿科', 124, 124, '陆嘉宁', '主治医师', '2026-06-23', 'MORNING', 28.00, 'COMPLETED', 'PAID', 9016, 1016, NULL, NULL
    UNION ALL SELECT 1017, 'REG202606230017', 1017, 1017, 11017, 103, '消化内科', 123, 123, '秦牧', '副主任医师', '2026-06-24', 'MORNING', 30.00, 'WAITING', 'PAID', 9017, 1017, NULL, NULL
    UNION ALL SELECT 1018, 'REG202606230018', 1018, 1018, 11018, 102, '心血管内科', 122, 122, '罗安琪', '主治医师', '2026-06-24', 'AFTERNOON', 32.00, 'COMPLETED', 'PAID', 9018, 1018, NULL, NULL
    UNION ALL SELECT 1019, 'REG202606230019', 1019, 1019, 11019, 105, '皮肤科', 125, 125, '高岚', '副主任医师', '2026-06-24', 'AFTERNOON', 28.00, 'IN_CONSULTATION', 'PAID', 9019, 1019, NULL, NULL
    UNION ALL SELECT 1020, 'REG202606230020', 1020, 1020, 11020, 106, '耳鼻喉科', 126, 126, '冯越', '副主任医师', '2026-06-25', 'MORNING', 28.00, 'WAITING_PAYMENT', 'UNPAID', 9020, NULL, NULL, NULL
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
       seed.appointment_date, seed.queue_no, seed.status, seed.called_at, seed.accepted_at, seed.finished_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 1011 AS registration_id, 1011 AS patient_id, 101 AS department_id, 121 AS doctor_profile_id, '2026-06-23' AS appointment_date, 3 AS queue_no, 'WAITING' AS status, NULL AS called_at, NULL AS accepted_at, NULL AS finished_at
    UNION ALL SELECT 1012, 1012, 1012, 102, 122, '2026-06-23', 1, 'IN_CONSULTATION', '2026-06-23 09:00:00', '2026-06-23 09:10:00', NULL
    UNION ALL SELECT 1013, 1013, 1013, 103, 123, '2026-06-23', 2, 'DONE', '2026-06-23 09:35:00', '2026-06-23 09:50:00', '2026-06-23 10:18:00'
    UNION ALL SELECT 1014, 1014, 1014, 105, 125, '2026-06-23', 1, 'DONE', '2026-06-23 10:05:00', '2026-06-23 10:20:00', '2026-06-23 10:42:00'
    UNION ALL SELECT 1015, 1015, 1015, 106, 126, '2026-06-23', 1, 'DONE', '2026-06-23 10:25:00', '2026-06-23 10:35:00', '2026-06-23 11:02:00'
    UNION ALL SELECT 1016, 1016, 1016, 104, 124, '2026-06-23', 1, 'DONE', '2026-06-23 10:40:00', '2026-06-23 10:50:00', '2026-06-23 11:20:00'
    UNION ALL SELECT 1017, 1017, 1017, 103, 123, '2026-06-24', 1, 'WAITING', NULL, NULL, NULL
    UNION ALL SELECT 1018, 1018, 1018, 102, 122, '2026-06-24', 2, 'DONE', '2026-06-24 14:00:00', '2026-06-24 14:10:00', '2026-06-24 14:38:00'
    UNION ALL SELECT 1019, 1019, 1019, 105, 125, '2026-06-24', 3, 'IN_CONSULTATION', '2026-06-24 14:20:00', '2026-06-24 14:30:00', NULL
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM queue_ticket existing
    WHERE existing.id = seed.id OR existing.registration_id = seed.registration_id
);

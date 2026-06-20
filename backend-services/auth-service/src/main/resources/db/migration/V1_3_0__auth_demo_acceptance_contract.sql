UPDATE user_account
SET password_hash = '$2a$10$McD4xYhCVHCKGkZHBNIkT.vpsFDn/UkQ.PXCdQ6ZWENSJP6IVFKNu'
WHERE username IN ('admin', 'doctor_demo', 'patient_demo', 'pharmacy_demo', 'exam_doctor_demo', 'lab_doctor_demo');

UPDATE user_account
SET username = 'admin_demo'
WHERE username = 'admin';

UPDATE user_account
SET patient_id = 1
WHERE username = 'patient_demo';

UPDATE user_account
SET staff_id = 1,
    profile_id = 1,
    department_id = 1
WHERE username = 'doctor_demo';

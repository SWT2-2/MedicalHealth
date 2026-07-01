USE his_auth;

-- doctor_resp_demo is the documented demo account for 林雨辰, whose catalog
-- doctor_profile_id/staff_id are both 101. Keep 陈知远 on doctor_resp_chen.
UPDATE user_account
SET staff_id = 101,
    department_id = 101,
    profile_id = 101,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE username = 'doctor_resp_demo'
  AND default_role = 'DOCTOR';

UPDATE user_account
SET staff_id = 121,
    department_id = 101,
    profile_id = 121,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE username = 'doctor_resp_chen'
  AND default_role = 'DOCTOR';

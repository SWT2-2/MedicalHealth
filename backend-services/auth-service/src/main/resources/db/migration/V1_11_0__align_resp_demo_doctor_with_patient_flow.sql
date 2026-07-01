USE his_auth;

-- The patient demo flow currently prioritizes the current respiratory schedule
-- for doctor profile 121. Keep the documented doctor_resp_demo account aligned
-- with that flow so newly registered and paid patients appear in the queue.
UPDATE user_account
SET staff_id = 121,
    department_id = 101,
    profile_id = 121,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE username = 'doctor_resp_demo'
  AND default_role = 'DOCTOR';

UPDATE user_account
SET staff_id = 101,
    department_id = 101,
    profile_id = 101,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE username = 'doctor_resp_linyuchen'
  AND default_role = 'DOCTOR';

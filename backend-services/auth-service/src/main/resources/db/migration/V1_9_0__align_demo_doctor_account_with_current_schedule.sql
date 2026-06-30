USE his_auth;

-- The documented demo doctor account must match the respiratory schedules that
-- patients receive from the triage flow. Otherwise a patient can register
-- successfully but doctor_resp_demo cannot see or accept the queue ticket.
UPDATE user_account
SET staff_id = 121,
    department_id = 101,
    profile_id = 121,
    updated_at = NOW(6),
    updated_by = 'system'
WHERE username = 'doctor_resp_demo'
  AND default_role = 'DOCTOR';

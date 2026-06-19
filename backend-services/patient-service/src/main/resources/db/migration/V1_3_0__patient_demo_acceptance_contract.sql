UPDATE patient_profile
SET auth_account_id = 100003,
    auth_username = 'patient_demo',
    account_binding_status = 'BOUND',
    binding_failure_reason = NULL
WHERE phone = '13800000000';

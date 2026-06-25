INSERT INTO patient_profile (id, patient_no, real_name, gender, birth_date, phone, id_document_type, id_document_no,
    status, profile_status, auth_account_id, auth_username, account_binding_status, created_at, updated_at, version)
VALUES (1, 'P202606170001', '演示患者', 'UNKNOWN', '1990-01-01', '13800000000', 'ID_CARD', '110101199001010007',
    'ACTIVE', 'COMPLETE', 10001, 'patient_demo', 'BOUND', NOW(), NOW(), 0);

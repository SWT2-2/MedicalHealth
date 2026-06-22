USE his_auth;

INSERT INTO user_account (account_id, username, password_hash, account_status, default_role,
                          patient_id, staff_id, department_id, profile_id, tenant,
                          token_version, permissions_version, created_at, updated_at, created_by, updated_by, version)
SELECT seed.account_id, seed.username, '$2a$10$McD4xYhCVHCKGkZHBNIkT.vpsFDn/UkQ.PXCdQ6ZWENSJP6IVFKNu',
       'ACTIVE', seed.default_role, seed.patient_id, seed.staff_id, seed.department_id, seed.profile_id, 'default',
       0, 0, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 100101 AS account_id, 'doctor_resp_demo' AS username, 'DOCTOR' AS default_role, NULL AS patient_id, 101 AS staff_id, 101 AS department_id, 101 AS profile_id
    UNION ALL SELECT 100102, 'doctor_cardio_demo', 'DOCTOR', NULL, 102, 102, 102
    UNION ALL SELECT 100103, 'doctor_digest_demo', 'DOCTOR', NULL, 103, 103, 103
    UNION ALL SELECT 100104, 'doctor_peds_demo', 'DOCTOR', NULL, 104, 104, 104
    UNION ALL SELECT 100105, 'doctor_derm_demo', 'DOCTOR', NULL, 105, 105, 105
    UNION ALL SELECT 100106, 'doctor_ent_demo', 'DOCTOR', NULL, 106, 106, 106
    UNION ALL SELECT 100107, 'exam_ct_demo', 'EXAM_DOCTOR', NULL, 201, 201, NULL
    UNION ALL SELECT 100108, 'lab_blood_demo', 'LAB_DOCTOR', NULL, 202, 202, NULL
    UNION ALL SELECT 100109, 'pharmacy_day_demo', 'PHARMACY', NULL, 301, 301, NULL
    UNION ALL SELECT 100110, 'cashier_day_demo', 'CASHIER', NULL, 401, 401, NULL
    UNION ALL SELECT 100111, 'treatment_day_demo', 'TREATMENT', NULL, 501, 501, NULL
    UNION ALL SELECT 100201, 'patient_li_ming', 'PATIENT', 1001, NULL, NULL, NULL
    UNION ALL SELECT 100202, 'patient_wang_fang', 'PATIENT', 1002, NULL, NULL, NULL
    UNION ALL SELECT 100203, 'patient_chen_lei', 'PATIENT', 1003, NULL, NULL, NULL
    UNION ALL SELECT 100204, 'patient_zhao_min', 'PATIENT', 1004, NULL, NULL, NULL
    UNION ALL SELECT 100205, 'patient_sun_qiang', 'PATIENT', 1005, NULL, NULL, NULL
    UNION ALL SELECT 100206, 'patient_zhou_yu', 'PATIENT', 1006, NULL, NULL, NULL
    UNION ALL SELECT 100207, 'patient_wu_hao', 'PATIENT', 1007, NULL, NULL, NULL
    UNION ALL SELECT 100208, 'patient_xu_jie', 'PATIENT', 1008, NULL, NULL, NULL
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM user_account existing
    WHERE existing.account_id = seed.account_id OR existing.username = seed.username
);

INSERT INTO user_account_role (user_account_id, role_code)
SELECT ua.id, ua.default_role
FROM user_account ua
WHERE ua.account_id BETWEEN 100101 AND 100208
  AND NOT EXISTS (
      SELECT 1 FROM user_account_role existing
      WHERE existing.user_account_id = ua.id
        AND existing.role_code = ua.default_role
  );


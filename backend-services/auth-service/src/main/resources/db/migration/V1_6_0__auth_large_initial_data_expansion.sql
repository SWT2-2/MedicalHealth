USE his_auth;

INSERT INTO user_account (account_id, username, password_hash, account_status, default_role,
                          patient_id, staff_id, department_id, profile_id, tenant,
                          token_version, permissions_version, created_at, updated_at, created_by, updated_by, version)
SELECT seed.account_id, seed.username, '$2a$10$McD4xYhCVHCKGkZHBNIkT.vpsFDn/UkQ.PXCdQ6ZWENSJP6IVFKNu',
       'ACTIVE', seed.default_role, seed.patient_id, seed.staff_id, seed.department_id, seed.profile_id, 'default',
       0, 0, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 100121 AS account_id, 'doctor_resp_chen' AS username, 'DOCTOR' AS default_role, NULL AS patient_id, 121 AS staff_id, 101 AS department_id, 121 AS profile_id
    UNION ALL SELECT 100122, 'doctor_card_luo', 'DOCTOR', NULL, 122, 102, 122
    UNION ALL SELECT 100123, 'doctor_digest_qin', 'DOCTOR', NULL, 123, 103, 123
    UNION ALL SELECT 100124, 'doctor_peds_lu', 'DOCTOR', NULL, 124, 104, 124
    UNION ALL SELECT 100125, 'doctor_derm_gao', 'DOCTOR', NULL, 125, 105, 125
    UNION ALL SELECT 100126, 'doctor_ent_feng', 'DOCTOR', NULL, 126, 106, 126
    UNION ALL SELECT 100127, 'exam_ultrasound_liu', 'EXAM_DOCTOR', NULL, 221, 201, NULL
    UNION ALL SELECT 100128, 'lab_biochem_hu', 'LAB_DOCTOR', NULL, 222, 202, NULL
    UNION ALL SELECT 100129, 'pharmacy_night_ma', 'PHARMACY', NULL, 321, 301, NULL
    UNION ALL SELECT 100130, 'cashier_settlement_yang', 'CASHIER', NULL, 421, 401, NULL
    UNION ALL SELECT 100131, 'treatment_wound_liu', 'TREATMENT', NULL, 521, 501, NULL
    UNION ALL SELECT 100211, 'patient_yan_wei', 'PATIENT', 1011, NULL, NULL, NULL
    UNION ALL SELECT 100212, 'patient_li_na', 'PATIENT', 1012, NULL, NULL, NULL
    UNION ALL SELECT 100213, 'patient_zhang_hui', 'PATIENT', 1013, NULL, NULL, NULL
    UNION ALL SELECT 100214, 'patient_liu_yang', 'PATIENT', 1014, NULL, NULL, NULL
    UNION ALL SELECT 100215, 'patient_he_jun', 'PATIENT', 1015, NULL, NULL, NULL
    UNION ALL SELECT 100216, 'patient_xie_tong', 'PATIENT', 1016, NULL, NULL, NULL
    UNION ALL SELECT 100217, 'patient_tan_yue', 'PATIENT', 1017, NULL, NULL, NULL
    UNION ALL SELECT 100218, 'patient_guo_lin', 'PATIENT', 1018, NULL, NULL, NULL
    UNION ALL SELECT 100219, 'patient_pan_min', 'PATIENT', 1019, NULL, NULL, NULL
    UNION ALL SELECT 100220, 'patient_song_ke', 'PATIENT', 1020, NULL, NULL, NULL
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM user_account existing
    WHERE existing.account_id = seed.account_id OR existing.username = seed.username
);

INSERT INTO user_account_role (user_account_id, role_code)
SELECT ua.id, ua.default_role
FROM user_account ua
WHERE ua.account_id BETWEEN 100121 AND 100220
  AND NOT EXISTS (
      SELECT 1 FROM user_account_role existing
      WHERE existing.user_account_id = ua.id
        AND existing.role_code = ua.default_role
  );

USE his_auth;

INSERT INTO role_permission_binding (role_code, permission_code, created_at, updated_at, version)
SELECT role_code, permission_code, NOW(6), NOW(6), 0
FROM (
    SELECT 'CASHIER' AS role_code, 'menu.cashier' AS permission_code
    UNION ALL SELECT 'CASHIER', 'auth.login'
    UNION ALL SELECT 'CASHIER', 'auth.switch-role'
    UNION ALL SELECT 'CASHIER', 'auth.me'
    UNION ALL SELECT 'CASHIER', 'auth.permissions'
    UNION ALL SELECT 'TREATMENT', 'menu.treatment'
    UNION ALL SELECT 'TREATMENT', 'auth.login'
    UNION ALL SELECT 'TREATMENT', 'auth.switch-role'
    UNION ALL SELECT 'TREATMENT', 'auth.me'
    UNION ALL SELECT 'TREATMENT', 'auth.permissions'
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM role_permission_binding existing
    WHERE existing.role_code = seed.role_code
      AND existing.permission_code = seed.permission_code
);

INSERT INTO user_account (account_id, username, password_hash, account_status, default_role,
                          patient_id, staff_id, department_id, profile_id, tenant,
                          token_version, permissions_version, created_at, updated_at, version)
SELECT 100007, 'treatment_demo', '$2a$10$McD4xYhCVHCKGkZHBNIkT.vpsFDn/UkQ.PXCdQ6ZWENSJP6IVFKNu', 'ACTIVE', 'TREATMENT',
       NULL, 1, 1, NULL, 'default', 0, 0, NOW(6), NOW(6), 0
WHERE NOT EXISTS (SELECT 1 FROM user_account WHERE account_id = 100007 OR username = 'treatment_demo');

INSERT INTO user_account (account_id, username, password_hash, account_status, default_role,
                          patient_id, staff_id, department_id, profile_id, tenant,
                          token_version, permissions_version, created_at, updated_at, version)
SELECT 100008, 'cashier_demo', '$2a$10$McD4xYhCVHCKGkZHBNIkT.vpsFDn/UkQ.PXCdQ6ZWENSJP6IVFKNu', 'ACTIVE', 'CASHIER',
       NULL, 1, NULL, NULL, 'default', 0, 0, NOW(6), NOW(6), 0
WHERE NOT EXISTS (SELECT 1 FROM user_account WHERE account_id = 100008 OR username = 'cashier_demo');

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'TREATMENT'
FROM user_account
WHERE account_id = 100007
  AND NOT EXISTS (
      SELECT 1 FROM user_account_role existing
      WHERE existing.user_account_id = user_account.id
        AND existing.role_code = 'TREATMENT'
  );

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'CASHIER'
FROM user_account
WHERE account_id = 100008
  AND NOT EXISTS (
      SELECT 1 FROM user_account_role existing
      WHERE existing.user_account_id = user_account.id
        AND existing.role_code = 'CASHIER'
  );

USE his_auth;

INSERT INTO role_definition (role_code, role_name, description, role_type, enabled, created_at, updated_at, version)
VALUES
    ('PATIENT', '患者', '患者端角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('DOCTOR', '医生', '医生工作站角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', '医技', '医技检查角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', '检查医生', '影像和医技检查角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', '检验医生', '取样化验检验角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('TREATMENT', '处置', '治疗处置角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('PHARMACY', '药房人员', '药房角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('CASHIER', '收费员', '收费结算角色', 'BUSINESS', 1, NOW(6), NOW(6), 0),
    ('ADMIN', '管理员', '系统管理角色', 'SYSTEM', 1, NOW(6), NOW(6), 0);

INSERT INTO permission_definition (permission_code, permission_name, description, permission_type, parent_code, sort_order, enabled, created_at, updated_at, version)
VALUES
    ('menu.patient', '患者菜单', '患者端菜单入口', 'MENU', NULL, 10, 1, NOW(6), NOW(6), 0),
    ('menu.doctor', '医生菜单', '医生工作站菜单入口', 'MENU', NULL, 20, 1, NOW(6), NOW(6), 0),
    ('menu.medical-tech', '医技菜单', '医技菜单入口', 'MENU', NULL, 30, 1, NOW(6), NOW(6), 0),
    ('menu.treatment', '处置菜单', '处置菜单入口', 'MENU', NULL, 40, 1, NOW(6), NOW(6), 0),
    ('menu.pharmacy', '药房菜单', '药房菜单入口', 'MENU', NULL, 50, 1, NOW(6), NOW(6), 0),
    ('menu.cashier', '收费菜单', '收费菜单入口', 'MENU', NULL, 60, 1, NOW(6), NOW(6), 0),
    ('menu.admin', '管理菜单', '管理菜单入口', 'MENU', NULL, 70, 1, NOW(6), NOW(6), 0),
    ('auth.login', '登录', '账号登录', 'OPERATION', NULL, 100, 1, NOW(6), NOW(6), 0),
    ('auth.switch-role', '切换角色', '账号切换角色', 'OPERATION', NULL, 110, 1, NOW(6), NOW(6), 0),
    ('auth.me', '当前用户', '查询当前用户', 'OPERATION', NULL, 120, 1, NOW(6), NOW(6), 0),
    ('auth.permissions', '权限查询', '查询当前权限', 'OPERATION', NULL, 130, 1, NOW(6), NOW(6), 0),
    ('auth.account.bind', '绑定账号角色', '内部服务绑定账号角色', 'SERVICE_SCOPE', NULL, 200, 1, NOW(6), NOW(6), 0),
    ('auth.account.disable', '禁用账号', '内部服务禁用账号', 'SERVICE_SCOPE', NULL, 210, 1, NOW(6), NOW(6), 0),
    ('auth.permission.bind', '绑定角色权限', '内部服务绑定角色权限', 'SERVICE_SCOPE', NULL, 220, 1, NOW(6), NOW(6), 0);

INSERT INTO role_permission_binding (role_code, permission_code, created_at, updated_at, version)
VALUES
    ('PATIENT', 'menu.patient', NOW(6), NOW(6), 0),
    ('PATIENT', 'auth.login', NOW(6), NOW(6), 0),
    ('PATIENT', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('PATIENT', 'auth.me', NOW(6), NOW(6), 0),
    ('PATIENT', 'auth.permissions', NOW(6), NOW(6), 0),
    ('DOCTOR', 'menu.doctor', NOW(6), NOW(6), 0),
    ('DOCTOR', 'auth.login', NOW(6), NOW(6), 0),
    ('DOCTOR', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('DOCTOR', 'auth.me', NOW(6), NOW(6), 0),
    ('DOCTOR', 'auth.permissions', NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', 'menu.medical-tech', NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', 'auth.login', NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', 'auth.me', NOW(6), NOW(6), 0),
    ('MEDICAL_TECH', 'auth.permissions', NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', 'menu.medical-tech', NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', 'auth.login', NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', 'auth.me', NOW(6), NOW(6), 0),
    ('EXAM_DOCTOR', 'auth.permissions', NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', 'menu.medical-tech', NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', 'auth.login', NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', 'auth.me', NOW(6), NOW(6), 0),
    ('LAB_DOCTOR', 'auth.permissions', NOW(6), NOW(6), 0),
    ('PHARMACY', 'menu.pharmacy', NOW(6), NOW(6), 0),
    ('PHARMACY', 'auth.login', NOW(6), NOW(6), 0),
    ('PHARMACY', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('PHARMACY', 'auth.me', NOW(6), NOW(6), 0),
    ('PHARMACY', 'auth.permissions', NOW(6), NOW(6), 0),
    ('ADMIN', 'menu.admin', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.login', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.switch-role', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.me', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.permissions', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.account.bind', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.account.disable', NOW(6), NOW(6), 0),
    ('ADMIN', 'auth.permission.bind', NOW(6), NOW(6), 0);

INSERT INTO user_account (account_id, username, password_hash, account_status, default_role,
                          patient_id, staff_id, department_id, profile_id, tenant,
                          token_version, permissions_version, created_at, updated_at, version)
VALUES
    (100001, 'admin', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'ADMIN',
     NULL, 900001, NULL, NULL, 'default', 0, 0, NOW(6), NOW(6), 0),
    (100002, 'doctor_demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'DOCTOR',
     NULL, 900002, 800001, NULL, 'default', 0, 0, NOW(6), NOW(6), 0),
    (100003, 'patient_demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'PATIENT',
     700001, NULL, NULL, NULL, 'default', 0, 0, NOW(6), NOW(6), 0),
    (100004, 'pharmacy_demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'PHARMACY',
     NULL, 900004, NULL, NULL, 'default', 0, 0, NOW(6), NOW(6), 0),
    (100005, 'exam_doctor_demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'EXAM_DOCTOR',
     NULL, 900005, 800003, NULL, 'default', 0, 0, NOW(6), NOW(6), 0),
    (100006, 'lab_doctor_demo', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'ACTIVE', 'LAB_DOCTOR',
     NULL, 900006, 800004, NULL, 'default', 0, 0, NOW(6), NOW(6), 0);

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'ADMIN' FROM user_account WHERE account_id = 100001;

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'DOCTOR' FROM user_account WHERE account_id = 100002;

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'PATIENT' FROM user_account WHERE account_id = 100003;

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'PHARMACY' FROM user_account WHERE account_id = 100004;

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'EXAM_DOCTOR' FROM user_account WHERE account_id = 100005;

INSERT INTO user_account_role (user_account_id, role_code)
SELECT id, 'LAB_DOCTOR' FROM user_account WHERE account_id = 100006;

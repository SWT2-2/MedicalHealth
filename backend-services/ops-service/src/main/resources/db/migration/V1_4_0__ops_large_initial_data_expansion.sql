INSERT INTO ops_query_audit (
    id, stream, operator_id, operator_role, actor_type, tenant, trace_id, target_count, degraded,
    created_at, updated_at, version
)
SELECT seed.id, seed.stream, seed.operator_id, seed.operator_role, seed.actor_type, 'default', seed.trace_id,
       seed.target_count, seed.degraded, seed.created_at, seed.created_at, 0
FROM (
    SELECT 1301 AS id, 'HEALTH' AS stream, 'admin_demo' AS operator_id, 'ADMIN' AS operator_role, 'ADMIN' AS actor_type, 'ops-health-20260623-001' AS trace_id, 16 AS target_count, FALSE AS degraded, '2026-06-23 08:00:00' AS created_at
    UNION ALL SELECT 1302, 'OUTBOX', 'admin_demo', 'ADMIN', 'ADMIN', 'ops-outbox-20260623-001', 12, FALSE, '2026-06-23 09:00:00'
    UNION ALL SELECT 1303, 'INBOX', 'admin_demo', 'ADMIN', 'ADMIN', 'ops-inbox-20260623-001', 9, FALSE, '2026-06-23 09:05:00'
    UNION ALL SELECT 1304, 'HEALTH', 'admin_demo', 'ADMIN', 'ADMIN', 'ops-health-20260624-001', 16, FALSE, '2026-06-24 08:00:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_query_audit existing WHERE existing.id = seed.id);

INSERT INTO ops_target_health_snapshot (
    id, query_audit_id, service_name, stream, status, message, tenant, trace_id, checked_at,
    created_at, updated_at, version
)
SELECT seed.id, seed.query_audit_id, seed.service_name, 'HEALTH', seed.status, seed.message, 'default',
       seed.trace_id, seed.checked_at, seed.checked_at, seed.checked_at, 0
FROM (
    SELECT 13101 AS id, 1301 AS query_audit_id, 'auth-service' AS service_name, 'UP' AS status, '账号服务正常，初始化账号已加载。' AS message, 'ops-health-20260623-001' AS trace_id, '2026-06-23 08:00:00' AS checked_at
    UNION ALL SELECT 13102, 1301, 'catalog-service', 'UP', '目录服务正常，排班和基础项目可查询。', 'ops-health-20260623-001', '2026-06-23 08:00:01'
    UNION ALL SELECT 13103, 1301, 'patient-service', 'UP', '患者预问诊服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:02'
    UNION ALL SELECT 13104, 1301, 'registration-service', 'UP', '挂号队列服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:03'
    UNION ALL SELECT 13105, 1301, 'outpatient-service', 'UP', '门诊医嘱服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:04'
    UNION ALL SELECT 13106, 1301, 'medical-tech-service', 'UP', '医技服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:05'
    UNION ALL SELECT 13107, 1301, 'treatment-service', 'UP', '处置服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:06'
    UNION ALL SELECT 13108, 1301, 'prescription-service', 'UP', '处方审核服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:07'
    UNION ALL SELECT 13109, 1301, 'billing-service', 'UP', '收费结算服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:08'
    UNION ALL SELECT 13110, 1301, 'pharmacy-service', 'UP', '药房服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:09'
    UNION ALL SELECT 13111, 1301, 'medical-record-service', 'UP', '病历归档服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:10'
    UNION ALL SELECT 13112, 1301, 'ai-service', 'UP', 'AI 服务正常，DeepSeek 配置由环境变量读取。', 'ops-health-20260623-001', '2026-06-23 08:00:11'
    UNION ALL SELECT 13113, 1301, 'notification-service', 'UP', '通知服务正常。', 'ops-health-20260623-001', '2026-06-23 08:00:12'
    UNION ALL SELECT 13114, 1301, 'api-gateway', 'UP', '网关路由正常。', 'ops-health-20260623-001', '2026-06-23 08:00:13'
    UNION ALL SELECT 13115, 1301, 'mysql', 'UP', '数据库连接正常。', 'ops-health-20260623-001', '2026-06-23 08:00:14'
    UNION ALL SELECT 13116, 1301, 'redis', 'UP', '缓存连接正常。', 'ops-health-20260623-001', '2026-06-23 08:00:15'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_target_health_snapshot existing WHERE existing.id = seed.id);

INSERT INTO ops_command_audit (
    id, stream, event_id, action, service_name, subscriber_service, handler_name, operator_id, operator_role,
    actor_type, tenant, trace_id, idempotency_key, request_json, result_status, result_message, response_json,
    created_at, updated_at, version
)
SELECT seed.id, seed.stream, seed.event_id, seed.action, seed.service_name, seed.subscriber_service,
       seed.handler_name, seed.operator_id, seed.operator_role, 'ADMIN', 'default', seed.trace_id,
       seed.idempotency_key, seed.request_json, seed.result_status, seed.result_message, seed.response_json,
       seed.created_at, seed.created_at, 0
FROM (
    SELECT 13201 AS id, 'OUTBOX' AS stream, 9305 AS event_id, 'REPLAY' AS action, 'ai-service' AS service_name, 'medical-record-service' AS subscriber_service, 'medical-record.ai-stream-completed' AS handler_name, 'admin_demo' AS operator_id, 'ADMIN' AS operator_role, 'ops-replay-80106' AS trace_id, 'ops:replay:9305' AS idempotency_key, '{"eventId":9305,"reason":"补全病历草稿流式片段"}' AS request_json, 'SUCCEEDED' AS result_status, '已重放病历草稿完成事件。' AS result_message, '{"status":"REPLAYED","businessId":"80106"}' AS response_json, '2026-06-23 12:10:00' AS created_at
    UNION ALL SELECT 13202, 'INBOX', 1016, 'SKIP', 'notification-service', 'notification-service', 'notification.default-handler', 'admin_demo', 'ADMIN', 'ops-skip-refund-9511', 'ops:skip:1016', '{"reason":"患者端已展示退费中状态，重复通知跳过"}', 'SUCCEEDED', '已跳过重复通知。', '{"status":"SKIPPED"}', '2026-06-23 12:20:00'
    UNION ALL SELECT 13203, 'OUTBOX', 9512, 'REPLAY', 'billing-service', 'medical-record-service', 'medical-record.billing-refund-succeeded' AS handler_name, 'admin_demo', 'ADMIN', 'ops-replay-refund-9512', 'ops:replay:9512', '{"eventId":9512,"reason":"同步部分退费归档事实"}', 'SUCCEEDED', '已重放退费成功事件。', '{"status":"REPLAYED","refundId":9512}', '2026-06-24 15:25:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_command_audit existing WHERE existing.id = seed.id);

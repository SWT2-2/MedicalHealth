INSERT INTO ops_query_audit (
    id, stream, operator_id, operator_role, actor_type, tenant, trace_id, target_count, degraded,
    created_at, updated_at, version
)
SELECT seed.id, seed.stream, seed.operator_id, seed.operator_role, 'ADMIN', 'default', seed.trace_id,
       seed.target_count, FALSE, NOW(), NOW(), 0
FROM (
    SELECT 1001 AS id, 'OUTBOX' AS stream, 'admin_demo' AS operator_id, 'ADMIN' AS operator_role, 'ops-seed-outbox' AS trace_id, 6 AS target_count
    UNION ALL SELECT 1002, 'INBOX', 'admin_demo', 'ADMIN', 'ops-seed-inbox', 4
    UNION ALL SELECT 1003, 'HEALTH', 'admin_demo', 'ADMIN', 'ops-seed-health', 16
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_query_audit existing WHERE existing.id = seed.id);

INSERT INTO ops_target_health_snapshot (
    id, query_audit_id, service_name, stream, status, message, tenant, trace_id, checked_at,
    created_at, updated_at, version
)
SELECT seed.id, 1003, seed.service_name, 'HEALTH', seed.status, seed.message, 'default', 'ops-seed-health',
       NOW(), NOW(), NOW(), 0
FROM (
    SELECT 1101 AS id, 'auth-service' AS service_name, 'UP' AS status, '账号和权限服务正常' AS message
    UNION ALL SELECT 1102, 'catalog-service', 'UP', '基础目录服务正常'
    UNION ALL SELECT 1103, 'patient-service', 'UP', '患者和预问诊服务正常'
    UNION ALL SELECT 1104, 'registration-service', 'UP', '挂号队列服务正常'
    UNION ALL SELECT 1105, 'outpatient-service', 'UP', '门诊服务正常'
    UNION ALL SELECT 1106, 'medical-tech-service', 'UP', '医技服务正常'
    UNION ALL SELECT 1107, 'treatment-service', 'UP', '处置服务正常'
    UNION ALL SELECT 1108, 'prescription-service', 'UP', '处方服务正常'
    UNION ALL SELECT 1109, 'billing-service', 'UP', '收费服务正常'
    UNION ALL SELECT 1110, 'pharmacy-service', 'UP', '药房服务正常'
    UNION ALL SELECT 1111, 'medical-record-service', 'UP', '病历归档服务正常'
    UNION ALL SELECT 1112, 'ai-service', 'UP', 'Spring AI 服务正常'
    UNION ALL SELECT 1113, 'notification-service', 'UP', '通知服务正常'
    UNION ALL SELECT 1114, 'api-gateway', 'UP', '网关服务正常'
    UNION ALL SELECT 1115, 'mysql', 'UP', '数据库连接正常'
    UNION ALL SELECT 1116, 'redis', 'UP', '缓存连接正常'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_target_health_snapshot existing WHERE existing.id = seed.id);

INSERT INTO ops_command_audit (
    id, stream, event_id, action, service_name, subscriber_service, handler_name, operator_id, operator_role,
    actor_type, tenant, trace_id, idempotency_key, request_json, result_status, result_message, response_json,
    created_at, updated_at, version
)
SELECT seed.id, seed.stream, seed.event_id, seed.action, seed.service_name, seed.subscriber_service,
       seed.handler_name, 'admin_demo', 'ADMIN', 'ADMIN', 'default', seed.trace_id, seed.idempotency_key,
       seed.request_json, 'SUCCEEDED', seed.result_message, seed.response_json, NOW(), NOW(), 0
FROM (
    SELECT 1201 AS id, 'OUTBOX' AS stream, 9005 AS event_id, 'REPLAY' AS action, 'ai-service' AS service_name, 'medical-record-service' AS subscriber_service, 'medical-record.ai-stream-completed' AS handler_name, 'ops-replay-seed-1' AS trace_id, 'ops:replay:9005' AS idempotency_key, '{"eventId":9005}' AS request_json, '已重放病历流式完成事件' AS result_message, '{"status":"REPLAYED"}' AS response_json
    UNION ALL SELECT 1202, 'INBOX', 1002, 'SKIP', 'notification-service', 'notification-service', 'notification.default-handler', 'ops-skip-seed-1', 'ops:skip:1002', '{"reason":"历史重复通知"}', '已人工跳过重复通知', '{"status":"SKIPPED"}'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ops_command_audit existing WHERE existing.id = seed.id);


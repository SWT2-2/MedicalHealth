INSERT INTO notification_record (
    id, deduplication_key, source_event_id, source_event_type, source_action_id, source_command_id,
    source_service, notification_type, recipient_account_id, recipient_role, recipient_department_id,
    visit_case_id, primary_topic, title, content, severity, business_type, business_id, status,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.deduplication_key, seed.source_event_id, seed.source_event_type, seed.source_action_id,
       NULL, seed.source_service, seed.notification_type, seed.recipient_account_id, seed.recipient_role,
       seed.recipient_department_id, seed.visit_case_id, seed.primary_topic, seed.title, seed.content,
       seed.severity, seed.business_type, seed.business_id, seed.status, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'seed:queue:1001' AS deduplication_key, 'evt-queue-1001' AS source_event_id, 'QueueChangedEvent' AS source_event_type, NULL AS source_action_id, 'registration-service' AS source_service, 'QUEUE_CHANGED' AS notification_type, 100201 AS recipient_account_id, 'PATIENT' AS recipient_role, NULL AS recipient_department_id, 80001 AS visit_case_id, 'user:100201' AS primary_topic, '候诊队列已更新' AS title, '您在呼吸内科的候诊序号为 1，请关注叫号。' AS content, 'INFO' AS severity, 'REGISTRATION' AS business_type, '1001' AS business_id, 'UNREAD' AS status
    UNION ALL SELECT 1002, 'seed:medical-tech:1002', 'evt-medtech-1002', 'MedicalTechTaskCompletedEvent', NULL, 'medical-tech-service', 'MEDICAL_TECH_RESULT_READY', 100102, 'DOCTOR', 102, 80002, 'role:DOCTOR', '检查结果待复核', '患者王芳的心电图检查已完成，请进入医生端查看。', 'WARNING', 'MEDICAL_TECH_TASK', '1001', 'UNREAD'
    UNION ALL SELECT 1003, 'seed:rx:85003', 'evt-ai-rx-85003', 'AiHighRiskDetectedEvent', NULL, 'ai-service', 'AI_HIGH_RISK', 100102, 'DOCTOR', 102, 80002, 'role:DOCTOR', '处方审核需人工确认', '胸痛待查处方存在中等风险提示，请确认后再提交。', 'WARNING', 'PRESCRIPTION', '85003', 'UNREAD'
    UNION ALL SELECT 1004, 'seed:pharmacy:88001', 'evt-dispense-88001', 'DispenseCompletedEvent', NULL, 'pharmacy-service', 'DISPENSE_COMPLETED', 100205, 'PATIENT', NULL, 80004, 'user:100205', '药房发药完成', '您的鼻炎处方已完成发药。', 'INFO', 'PRESCRIPTION', '85001', 'READ'
    UNION ALL SELECT 1005, 'seed:archive:80005', NULL, NULL, 'archive-check:80005:1', 'medical-record-service', 'CASE_ARCHIVE_READY', 100104, 'DOCTOR', 104, 80005, 'role:DOCTOR', '病案已归档', '儿童发热咳嗽就诊记录已归档，可在病案管理查看。', 'INFO', 'CASE_ARCHIVE', '1301', 'UNREAD'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM notification_record existing
    WHERE existing.id = seed.id OR existing.deduplication_key = seed.deduplication_key
);

INSERT INTO notification_delivery (
    notification_id, topic, delivered_account_id, status, delivered_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT nr.id, nr.primary_topic, nr.recipient_account_id,
       CASE WHEN nr.status = 'READ' THEN 'DELIVERED' ELSE 'STORED' END,
       CASE WHEN nr.status = 'READ' THEN NOW() - INTERVAL 30 MINUTE ELSE NULL END,
       NOW(), NOW(), 'system', 'system', 0
FROM notification_record nr
WHERE nr.id BETWEEN 1001 AND 1005
  AND NOT EXISTS (SELECT 1 FROM notification_delivery existing WHERE existing.notification_id = nr.id);

INSERT INTO notification_cursor (
    id, account_id, last_seen_notification_id, updated_seen_at, created_at, updated_at, created_by, updated_by, version
)
SELECT 1101, 100205, 1004, NOW() - INTERVAL 25 MINUTE, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM notification_cursor WHERE id = 1101 OR account_id = 100205);


INSERT INTO notification_record (
    id, deduplication_key, source_event_id, source_event_type, source_action_id, source_command_id,
    source_service, notification_type, recipient_account_id, recipient_role, recipient_department_id,
    visit_case_id, primary_topic, title, content, severity, business_type, business_id, status,
    read_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.deduplication_key, seed.source_event_id, seed.source_event_type, seed.source_action_id,
       NULL, seed.source_service, seed.notification_type, seed.recipient_account_id, seed.recipient_role,
       seed.recipient_department_id, seed.visit_case_id, seed.primary_topic, seed.title, seed.content,
       seed.severity, seed.business_type, seed.business_id, seed.status, seed.read_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'seed:queue:1011' AS deduplication_key, 'evt-queue-1011' AS source_event_id, 'QueueChangedEvent' AS source_event_type, NULL AS source_action_id, 'registration-service' AS source_service, 'QUEUE_CHANGED' AS notification_type, 100211 AS recipient_account_id, 'PATIENT' AS recipient_role, NULL AS recipient_department_id, 80101 AS visit_case_id, 'user:100211' AS primary_topic, '候诊队列已更新' AS title, '您在呼吸内科的候诊序号为 3，请关注叫号。' AS content, 'INFO' AS severity, 'REGISTRATION' AS business_type, '1011' AS business_id, 'UNREAD' AS status, NULL AS read_at
    UNION ALL SELECT 1012, 'seed:chest-pain:1012', 'evt-triage-1012', 'PreConsultationTriageCompletedEvent', NULL, 'patient-service', 'HIGH_URGENCY_TRIAGE', 100122, 'DOCTOR', 102, 80102, 'role:DOCTOR', '高优先级胸痛患者' AS title, '患者李娜胸痛伴出汗，已进入心血管内科就诊流程。', 'CRITICAL', 'VISIT_CASE', '80102', 'UNREAD', NULL
    UNION ALL SELECT 1013, 'seed:medtech-result:1011', 'evt-medtech-1011', 'MedicalTechResultConfirmedEvent', NULL, 'medical-tech-service', 'MEDICAL_TECH_RESULT_READY', 100122, 'DOCTOR', 102, 80102, 'role:DOCTOR', '心电图结果已确认', '患者李娜的十二导联心电图结果已确认。', 'WARNING', 'MEDICAL_TECH_TASK', '1011', 'UNREAD', NULL
    UNION ALL SELECT 1014, 'seed:billing-unpaid:9213', 'evt-billing-9213', 'ChargeBillCreatedEvent', NULL, 'billing-service', 'PAYMENT_REQUIRED', 100213, 'PATIENT', NULL, 80103, 'user:100213', '处方费用待支付', '您的急性胃炎处方费用待支付，支付后可到药房取药。', 'INFO', 'CHARGE_BILL', '9213', 'UNREAD', NULL
    UNION ALL SELECT 1015, 'seed:pharmacy-prepared:88214', 'evt-pharmacy-88214', 'DispensePreparedEvent', NULL, 'pharmacy-service', 'DISPENSE_PREPARED', 100214, 'PATIENT', NULL, 80104, 'user:100214', '药品已备好', '您的湿疹皮炎处方已备药，请到门诊药房取药。', 'INFO', 'DISPENSE_ORDER', '88214', 'READ', '2026-06-23 11:02:00'
    UNION ALL SELECT 1016, 'seed:refund:9511', 'evt-refund-9511', 'RefundAppliedEvent', NULL, 'billing-service', 'REFUND_IN_PROGRESS', 100215, 'PATIENT', NULL, 80105, 'user:100215', '退费申请已提交', '甲状腺超声退费申请已提交，处理完成后将通知您。', 'WARNING', 'REFUND', '9511', 'UNREAD', NULL
    UNION ALL SELECT 1017, 'seed:archive:80106', 'evt-archive-80106', 'CaseArchivedEvent', NULL, 'medical-record-service', 'CASE_ARCHIVED', 100124, 'DOCTOR', 104, 80106, 'role:DOCTOR', '病案已归档', '患者谢彤的儿科就诊病案已归档。', 'INFO', 'CASE_ARCHIVE', '1316', 'UNREAD', NULL
    UNION ALL SELECT 1018, 'seed:treatment:1012', 'evt-treatment-1012', 'TreatmentTaskStartedEvent', NULL, 'treatment-service', 'TREATMENT_IN_PROGRESS', 100219, 'PATIENT', NULL, 80109, 'user:100219', '处置进行中', '您的小创面清创处置正在执行。', 'INFO', 'TREATMENT_TASK', '1012', 'UNREAD', NULL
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
       CASE WHEN nr.status = 'READ' THEN nr.read_at ELSE NULL END,
       NOW(), NOW(), 'system', 'system', 0
FROM notification_record nr
WHERE nr.id BETWEEN 1011 AND 1018
  AND NOT EXISTS (SELECT 1 FROM notification_delivery existing WHERE existing.notification_id = nr.id);

INSERT INTO notification_cursor (
    id, account_id, last_seen_notification_id, updated_seen_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.account_id, seed.last_seen_notification_id, seed.updated_seen_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1111 AS id, 100214 AS account_id, 1015 AS last_seen_notification_id, '2026-06-23 11:02:00' AS updated_seen_at
    UNION ALL SELECT 1112, 100205, 1004, '2026-06-22 09:35:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM notification_cursor existing WHERE existing.id = seed.id OR existing.account_id = seed.account_id);

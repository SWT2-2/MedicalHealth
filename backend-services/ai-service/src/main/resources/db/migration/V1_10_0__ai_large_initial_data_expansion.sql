INSERT INTO ai_interaction_record (
    id, record_no, scenario, business_type, business_id, patient_id, operator_staff_id,
    prompt_version, mode, status, input_snapshot, result_json, warning_json, metadata_json,
    rag_hit, rag_summary, completed_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.record_no, seed.scenario, seed.business_type, seed.business_id, seed.patient_id,
       seed.operator_staff_id, seed.prompt_version, 'SPRING_AI', 'SUCCEEDED', seed.input_snapshot,
       seed.result_json, seed.warning_json, seed.metadata_json, seed.rag_hit, seed.rag_summary,
       seed.completed_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9301 AS id, 'AIR-SEED-TRIAGE-1011' AS record_no, 'TRIAGE' AS scenario, 'PRE_CONSULTATION' AS business_type, 'PCS202606230011' AS business_id, 1011 AS patient_id, NULL AS operator_staff_id, 'triage-v1' AS prompt_version, '{"chiefComplaint":"咳嗽咳痰伴低热"}' AS input_snapshot, '{"recommendedDepartmentName":"呼吸内科","urgency":"MEDIUM","doctorReviewRequired":true}' AS result_json, '[]' AS warning_json, '{"provider":"deepseek","model":"deepseek-chat","seedData":true}' AS metadata_json, TRUE AS rag_hit, '咳嗽咳痰分诊知识命中' AS rag_summary, '2026-06-23 08:18:00' AS completed_at
    UNION ALL SELECT 9302, 'AIR-SEED-TRIAGE-1012', 'TRIAGE', 'PRE_CONSULTATION', 'PCS202606230012', 1012, NULL, 'triage-v1', '{"chiefComplaint":"胸痛胸闷"}', '{"recommendedDepartmentName":"心血管内科","urgency":"HIGH","doctorReviewRequired":true}', '[{"severity":"HIGH","message":"胸痛伴出汗需优先评估"}]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '胸痛急症分诊知识命中', '2026-06-23 08:33:00'
    UNION ALL SELECT 9303, 'AIR-SEED-ORDER-80102', 'ORDER_SUGGESTION', 'VISIT', '80102', 1012, 122, 'order-suggestion-v1', '{"visitCaseId":80102,"diagnosis":"胸痛待查"}', '{"examSuggestions":["十二导联心电图"],"labSuggestions":["血脂四项"],"doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '胸痛检查建议知识命中', '2026-06-23 09:12:00'
    UNION ALL SELECT 9304, 'AIR-SEED-RX-85118', 'PRESCRIPTION_REVIEW', 'PRESCRIPTION', '85118', 1018, 122, 'prescription-review-v1', '{"prescriptionId":85118,"diagnosis":"原发性高血压"}', '{"riskLevel":"MEDIUM","manualOverrideRequired":true,"doctorReviewRequired":true}', '[{"severity":"MEDIUM","message":"硝酸甘油需当面交代用法"}]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '高血压用药审核知识命中', '2026-06-24 14:43:00'
    UNION ALL SELECT 9305, 'AIR-SEED-MR-80106', 'MEDICAL_RECORD_DRAFT', 'VISIT', '80106', 1016, 124, 'medical-record-draft-v1', '{"visitCaseId":80106,"sources":["diagnosis","medicalTech","treatment","pharmacy"]}', '{"diagnosis":"急性胃肠炎","archiveWarnings":["LAB_PENDING"],"doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '儿童腹泻病历结构化知识命中', '2026-06-23 12:02:00'
    UNION ALL SELECT 9306, 'AIR-SEED-IMAGE-1011', 'IMAGE_ANALYSIS', 'IMAGE_ATTACHMENT', 'img-ecg-1011', 1012, 201, 'image-analysis-v1', '{"imageId":"img-ecg-1011","taskId":1011}', '{"findings":["未见急性ST段抬高"],"riskLevel":"LOW","doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '心电图分析复核规范知识命中', '2026-06-23 09:36:00'
    UNION ALL SELECT 9307, 'AIR-SEED-SCHEDULE-RESP-202607', 'SCHEDULE_SUGGESTION', 'SCHEDULE_SUGGESTION_DRAFT', '91001', NULL, 421, 'schedule-suggestion-v1', '{"departmentId":101,"startDate":"2026-07-07","endDate":"2026-07-13"}', '{"strategy":"workload_balance","recommendedSlots":2,"adminReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '排班规则知识命中', '2026-06-23 10:05:00'
    UNION ALL SELECT 9308, 'AIR-SEED-SCHEDULE-CARD-202607', 'SCHEDULE_SUGGESTION', 'SCHEDULE_SUGGESTION_DRAFT', '91002', NULL, 421, 'schedule-suggestion-v1', '{"departmentId":102,"startDate":"2026-07-07","endDate":"2026-07-13"}', '{"strategy":"chest_pain_capacity","recommendedSlots":2,"adminReviewRequired":true}', '[{"severity":"INFO","message":"存在一个排班冲突项"}]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '心血管排班规则知识命中', '2026-06-23 10:10:00'
    UNION ALL SELECT 9311, 'AIR-SEED-EXAM-1011', 'EXAMINATION_REPORT_ASSIST', 'MEDICAL_TECH_TASK', '1011', 1012, 201, 'exam-report-v1', '{"taskId":1011,"itemName":"十二导联心电图"}', '{"impression":"窦性心律，未见急性ST段抬高","doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '心电图报告规范知识命中', '2026-06-23 09:35:00'
    UNION ALL SELECT 9312, 'AIR-SEED-LAB-1012', 'LAB_REPORT_ASSIST', 'MEDICAL_TECH_TASK', '1012', 1012, 222, 'lab-report-v1', '{"taskId":1012,"itemName":"血脂四项"}', '{"summary":"LDL-C偏高","doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '血脂解释知识命中', '2026-06-23 10:18:00'
    UNION ALL SELECT 9314, 'AIR-SEED-LAB-1014', 'LAB_REPORT_ASSIST', 'MEDICAL_TECH_TASK', '1014', 1016, 202, 'lab-report-v1', '{"taskId":1014,"itemName":"血常规"}', '{"summary":"白细胞轻度升高","doctorReviewRequired":true}', '[]', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '血常规解释知识命中', '2026-06-23 11:50:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_interaction_record existing WHERE existing.id = seed.id OR existing.record_no = seed.record_no);

INSERT INTO ai_stream_session (
    id, session_no, ai_record_id, scenario, status, stream_access_token, final_result, completed_at,
    business_type, business_id, patient_id, operator_staff_id, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.session_no, seed.ai_record_id, seed.scenario, 'COMPLETED', seed.stream_access_token,
       seed.final_result, seed.completed_at, seed.business_type, seed.business_id,
       seed.patient_id, seed.operator_staff_id, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 93051 AS id, 'AIS-SEED-80106' AS session_no, 9305 AS ai_record_id, 'MEDICAL_RECORD_DRAFT' AS scenario, 'seed-token-80106' AS stream_access_token, '主诉：儿童发热腹泻一天。诊断：急性胃肠炎。建议补液和观察尿量。' AS final_result, '2026-06-23 12:02:00' AS completed_at, 'VISIT' AS business_type, '80106' AS business_id, 1016 AS patient_id, 124 AS operator_staff_id
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_stream_session existing WHERE existing.id = seed.id OR existing.session_no = seed.session_no);

INSERT INTO ai_stream_fragment (
    id, stream_session_id, sequence_no, content, final_chunk, event_type, checksum,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, 93051, seed.sequence_no, seed.content, seed.final_chunk, seed.event_type, seed.checksum,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 93061 AS id, 1 AS sequence_no, '主诉：儿童发热腹泻一天。' AS content, FALSE AS final_chunk, 'chunk' AS event_type, 'seed-stream-80106-1' AS checksum
    UNION ALL SELECT 93062, 2, '诊断：急性胃肠炎。', FALSE, 'chunk', 'seed-stream-80106-2'
    UNION ALL SELECT 93063, 3, '建议补液和观察尿量。', TRUE, 'final', 'seed-stream-80106-3'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM ai_stream_fragment existing
    WHERE existing.stream_session_id = 93051 AND existing.sequence_no = seed.sequence_no
);

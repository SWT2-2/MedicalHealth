UPDATE ai_interaction_record
SET mode = 'SPRING_AI',
    status = 'SUCCEEDED',
    metadata_json = '{"provider":"deepseek","migratedFrom":"MOCK"}'
WHERE mode = 'MOCK';

INSERT INTO ai_interaction_record (
    id, record_no, scenario, business_type, business_id, patient_id, operator_staff_id,
    prompt_version, mode, status, input_snapshot, result_json, warning_json, metadata_json,
    rag_hit, rag_summary, completed_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.record_no, seed.scenario, seed.business_type, seed.business_id, seed.patient_id,
       seed.operator_staff_id, seed.prompt_version, 'SPRING_AI', 'SUCCEEDED', seed.input_snapshot,
       seed.result_json, '[]', seed.metadata_json, seed.rag_hit, seed.rag_summary,
       seed.completed_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9001 AS id, 'AIR-SEED-TRIAGE-1001' AS record_no, 'TRIAGE' AS scenario, 'PRE_CONSULTATION' AS business_type, 'PCS202606220001' AS business_id, 1001 AS patient_id, NULL AS operator_staff_id, 'triage-v1' AS prompt_version, '{"chiefComplaint":"咳嗽伴气短"}' AS input_snapshot, '{"recommendedDepartmentName":"呼吸内科","urgency":"MEDIUM","doctorReviewRequired":true}' AS result_json, '{"provider":"deepseek","model":"deepseek-chat","seedData":true}' AS metadata_json, TRUE AS rag_hit, '呼吸道症状分诊知识命中' AS rag_summary, '2026-06-22 07:40:00' AS completed_at
    UNION ALL SELECT 9002, 'AIR-SEED-TRIAGE-1002', 'TRIAGE', 'PRE_CONSULTATION', 'PCS202606220002', 1002, NULL, 'triage-v1', '{"chiefComplaint":"胸闷心悸"}', '{"recommendedDepartmentName":"心血管内科","urgency":"HIGH","doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '胸痛胸闷分诊知识命中', '2026-06-22 08:00:00'
    UNION ALL SELECT 9003, 'AIR-SEED-ORDER-80002', 'ORDER_SUGGESTION', 'VISIT', '80002', 1002, 102, 'order-suggestion-v1', '{"visitCaseId":80002,"diagnosis":"胸痛待查"}', '{"examSuggestions":["十二导联心电图"],"labSuggestions":["心肌酶谱"],"doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '胸痛检查建议知识命中', '2026-06-22 09:00:00'
    UNION ALL SELECT 9004, 'AIR-SEED-RX-85003', 'PRESCRIPTION_REVIEW', 'PRESCRIPTION', '85003', 1002, 102, 'prescription-review-v1', '{"prescriptionId":85003,"diagnosis":"胸痛待查"}', '{"riskLevel":"MEDIUM","medicationSuggestions":"结合心率和检查结果确认","doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '高血压用药审核知识命中', '2026-06-22 09:40:00'
    UNION ALL SELECT 9005, 'AIR-SEED-MR-80005', 'MEDICAL_RECORD_DRAFT', 'VISIT', '80005', 1006, 104, 'medical-record-draft-v1', '{"visitCaseId":80005,"source":"full-flow"}', '{"chiefComplaint":"儿童发热咳嗽两天","diagnosis":"急性上呼吸道感染","doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '病历结构化模板知识命中', '2026-06-22 09:35:00'
    UNION ALL SELECT 9006, 'AIR-SEED-IMAGE-1001', 'IMAGE_ANALYSIS', 'IMAGE_ATTACHMENT', 'img-ecg-1001', 1002, 201, 'image-analysis-v1', '{"imageId":"img-ecg-1001","taskId":1001}', '{"findings":["未见急性 ST 段抬高"],"riskLevel":"LOW","doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '影像分析复核规范知识命中', '2026-06-22 09:30:00'
    UNION ALL SELECT 9007, 'AIR-SEED-SCHEDULE-101', 'SCHEDULE_SUGGESTION', 'SCHEDULE_SUGGESTION_DRAFT', '91001', NULL, 900001, 'schedule-suggestion-v1', '{"departmentId":101,"dateRange":"next7days"}', '{"strategy":"balanced","items":[{"doctorProfileId":101,"timeSlot":"MORNING"}],"doctorReviewRequired":true}', '{"provider":"deepseek","model":"deepseek-chat","seedData":true}', TRUE, '排班规则知识命中', '2026-06-22 09:50:00'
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
    SELECT 9101 AS id, 'AIS-SEED-80005' AS session_no, 9005 AS ai_record_id, 'MEDICAL_RECORD_DRAFT' AS scenario, 'seed-token-80005' AS stream_access_token, '主诉：儿童发热咳嗽两天。诊断：急性上呼吸道感染。' AS final_result, '2026-06-22 09:35:00' AS completed_at, 'VISIT' AS business_type, '80005' AS business_id, 1006 AS patient_id, 104 AS operator_staff_id
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_stream_session existing WHERE existing.id = seed.id OR existing.session_no = seed.session_no);

INSERT INTO ai_stream_fragment (
    id, stream_session_id, sequence_no, content, final_chunk, event_type, checksum,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, 9101, seed.sequence_no, seed.content, seed.final_chunk, seed.event_type, seed.checksum,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 9201 AS id, 1 AS sequence_no, '主诉：儿童发热咳嗽两天。' AS content, FALSE AS final_chunk, 'chunk' AS event_type, 'seed-stream-1' AS checksum
    UNION ALL SELECT 9202, 2, '诊断：急性上呼吸道感染。', TRUE, 'final', 'seed-stream-2'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM ai_stream_fragment existing
    WHERE existing.stream_session_id = 9101 AND existing.sequence_no = seed.sequence_no
);

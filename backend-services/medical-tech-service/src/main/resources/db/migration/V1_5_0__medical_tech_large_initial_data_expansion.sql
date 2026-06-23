INSERT INTO medical_tech_task (
    id, task_no, task_type, status, medical_order_id, visit_case_id, registration_id, patient_id, charge_bill_id,
    payment_record_id, item_id, item_name, sample_collected_at, sample_collector_staff_id, accepted_at,
    accepted_by_staff_id, started_at, started_by_staff_id, completed_at, completed_by_staff_id, execution_summary,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_no, seed.task_type, seed.status, seed.medical_order_id, seed.visit_case_id,
       seed.registration_id, seed.patient_id, seed.charge_bill_id, seed.payment_record_id, seed.item_id,
       seed.item_name, seed.sample_collected_at, seed.sample_collector_staff_id, seed.accepted_at,
       seed.accepted_by_staff_id, seed.started_at, seed.started_by_staff_id, seed.completed_at,
       seed.completed_by_staff_id, seed.execution_summary, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1011 AS id, 'MT202606230011' AS task_no, 'EXAMINATION' AS task_type, 'FINAL_RESULT_CONFIRMED' AS status, 84102 AS medical_order_id, 80102 AS visit_case_id, 1012 AS registration_id, 1012 AS patient_id, 9112 AS charge_bill_id, 9342 AS payment_record_id, 2003 AS item_id, '十二导联心电图' AS item_name, NULL AS sample_collected_at, NULL AS sample_collector_staff_id, '2026-06-23 09:20:00' AS accepted_at, 201 AS accepted_by_staff_id, '2026-06-23 09:25:00' AS started_at, 201 AS started_by_staff_id, '2026-06-23 09:35:00' AS completed_at, 201 AS completed_by_staff_id, '心电图采集完成并由检查医生确认报告。' AS execution_summary
    UNION ALL SELECT 1012, 'MT202606230012', 'LAB_TEST', 'COMPLETED', 84103, 80102, 1012, 1012, 9113, 9343, 2306, '血脂四项', '2026-06-23 09:30:00', 222, '2026-06-23 09:35:00', 222, '2026-06-23 09:50:00', 222, '2026-06-23 10:20:00', 222, '血样已检测完成，等待检验医生确认最终报告。'
    UNION ALL SELECT 1013, 'MT202606230013', 'EXAMINATION', 'MANUAL_CLOSED', 84106, 80105, 1015, 1015, 9116, 9346, 2302, '甲状腺超声', NULL, NULL, '2026-06-23 11:25:00', 221, NULL, NULL, NULL, NULL, '医生复核后取消检查，任务人工关闭并进入退款队列。'
    UNION ALL SELECT 1014, 'MT202606230014', 'LAB_TEST', 'FINAL_RESULT_CONFIRMED', 84108, 80106, 1016, 1016, 9118, 9348, 2101, '血常规', '2026-06-23 11:15:00', 202, '2026-06-23 11:18:00', 202, '2026-06-23 11:25:00', 202, '2026-06-23 11:50:00', 202, '血常规结果已确认。'
    UNION ALL SELECT 1015, 'MT202606230015', 'LAB_TEST', 'ACCEPTED', 84109, 80106, 1016, 1016, 9119, 9349, 2304, '电解质', '2026-06-23 11:16:00', 222, '2026-06-23 11:20:00', 222, NULL, NULL, NULL, NULL, '样本已接收，等待上机检测。'
    UNION ALL SELECT 1016, 'MT202606230016', 'LAB_TEST', 'CREATED', 84111, 80108, 1018, 1018, 9121, 9351, 2305, '空腹血糖', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '患者已缴费，待采样。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_tech_task existing WHERE existing.id = seed.id OR existing.task_no = seed.task_no);

INSERT INTO ai_preliminary_report (
    id, task_id, report_content, source, ai_record_id, ai_record_no, ai_scenario, structured_result_json, status,
    review_comment, reviewed_by_staff_id, reviewed_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.report_content, 'ai-service', seed.ai_record_id, seed.ai_record_no, seed.ai_scenario,
       seed.structured_result_json, seed.status, seed.review_comment, seed.reviewed_by_staff_id, seed.reviewed_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1111 AS id, 1011 AS task_id, 'AI 辅助提示：窦性心律，未见急性 ST 段抬高，建议结合胸痛时间窗和心肌标志物。' AS report_content, 9311 AS ai_record_id, 'AIR-SEED-EXAM-1011' AS ai_record_no, 'EXAMINATION_REPORT_ASSIST' AS ai_scenario, '{"impression":"窦性心律，未见急性ST段抬高","doctorReviewRequired":true}' AS structured_result_json, 'ADOPTED' AS status, '检查医生复核一致' AS review_comment, 201 AS reviewed_by_staff_id, '2026-06-23 09:38:00' AS reviewed_at
    UNION ALL SELECT 1112, 1012, 'AI 辅助提示：血脂结果提示 LDL-C 偏高，建议医生结合心血管风险评估。', 9312, 'AIR-SEED-LAB-1012', 'LAB_REPORT_ASSIST', '{"summary":"LDL-C偏高","doctorReviewRequired":true}', 'READY_FOR_REVIEW', NULL, NULL, NULL
    UNION ALL SELECT 1113, 1014, 'AI 辅助提示：白细胞轻度升高，中性粒细胞比例升高，支持感染性过程。', 9314, 'AIR-SEED-LAB-1014', 'LAB_REPORT_ASSIST', '{"summary":"白细胞轻度升高","doctorReviewRequired":true}', 'ADOPTED', '检验医生复核一致', 202, '2026-06-23 11:52:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_preliminary_report existing WHERE existing.id = seed.id);

INSERT INTO final_result (
    id, task_id, result_content, conclusion, confirmed_by_staff_id, confirmed_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.result_content, seed.conclusion, seed.confirmed_by_staff_id, seed.confirmed_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1211 AS id, 1011 AS task_id, '心率 88 次/分，窦性心律，ST-T 未见急性缺血性改变。' AS result_content, '窦性心律，未见急性 ST 段抬高。' AS conclusion, 201 AS confirmed_by_staff_id, '2026-06-23 09:40:00' AS confirmed_at
    UNION ALL SELECT 1212, 1014, 'WBC 11.2*10^9/L，NEUT% 76%，HGB 126g/L，PLT 260*10^9/L。', '白细胞轻度升高，中性粒细胞比例升高。', 202, '2026-06-23 11:55:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM final_result existing WHERE existing.id = seed.id OR existing.task_id = seed.task_id);

INSERT INTO image_ai_analysis_record (
    id, task_id, image_id, finding_text, risk_level, confidence, overlay_json, overlay_schema_version,
    overlay_coordinate_system, source, review_status, ai_record_id, ai_record_no, structured_result_json,
    review_comment, reviewed_by_staff_id, reviewed_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.image_id, seed.finding_text, seed.risk_level, seed.confidence,
       seed.overlay_json, '1.0', 'NORMALIZED', 'ai-service', seed.review_status, seed.ai_record_id,
       seed.ai_record_no, seed.structured_result_json, seed.review_comment, seed.reviewed_by_staff_id,
       seed.reviewed_at, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1311 AS id, 1011 AS task_id, 'img-ecg-1011' AS image_id, '心电图波形未提示急性 ST 段抬高。' AS finding_text, 'LOW' AS risk_level, '0.89' AS confidence, '{"boxes":[{"label":"ST segment","x":0.31,"y":0.44,"w":0.20,"h":0.05}],"checksum":"seed-image-ai-1011"}' AS overlay_json, 'ADOPTED' AS review_status, 9313 AS ai_record_id, 'AIR-SEED-IMAGE-1011' AS ai_record_no, '{"findings":["未见急性ST段抬高"],"riskLevel":"LOW"}' AS structured_result_json, '检查医生复核一致' AS review_comment, 201 AS reviewed_by_staff_id, '2026-06-23 09:38:00' AS reviewed_at
) seed
WHERE NOT EXISTS (SELECT 1 FROM image_ai_analysis_record existing WHERE existing.id = seed.id);

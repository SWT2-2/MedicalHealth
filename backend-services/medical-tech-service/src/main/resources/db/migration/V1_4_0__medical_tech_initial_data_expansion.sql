INSERT INTO medical_tech_task (
    id, task_no, task_type, status, medical_order_id, visit_case_id, registration_id, patient_id, charge_bill_id,
    payment_record_id, item_id, item_name, sample_collected_at, sample_collector_staff_id, accepted_at,
    accepted_by_staff_id, started_at, started_by_staff_id, completed_at, completed_by_staff_id, execution_summary,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_no, seed.task_type, seed.status, seed.medical_order_id, seed.visit_case_id,
       seed.registration_id, seed.patient_id, seed.charge_bill_id, seed.payment_record_id, seed.item_id,
       seed.item_name,
       CASE WHEN seed.task_type = 'LAB_TEST' AND seed.status IN ('SAMPLE_COLLECTED', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'FINAL_RESULT_CONFIRMED') THEN NOW() - INTERVAL 70 MINUTE ELSE NULL END,
       CASE WHEN seed.task_type = 'LAB_TEST' AND seed.status IN ('SAMPLE_COLLECTED', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'FINAL_RESULT_CONFIRMED') THEN 202 ELSE NULL END,
       CASE WHEN seed.status IN ('ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'FINAL_RESULT_CONFIRMED') THEN NOW() - INTERVAL 60 MINUTE ELSE NULL END,
       CASE WHEN seed.task_type = 'LAB_TEST' THEN 202 ELSE 201 END,
       CASE WHEN seed.status IN ('IN_PROGRESS', 'COMPLETED', 'FINAL_RESULT_CONFIRMED') THEN NOW() - INTERVAL 45 MINUTE ELSE NULL END,
       CASE WHEN seed.task_type = 'LAB_TEST' THEN 202 ELSE 201 END,
       CASE WHEN seed.status IN ('COMPLETED', 'FINAL_RESULT_CONFIRMED') THEN NOW() - INTERVAL 25 MINUTE ELSE NULL END,
       CASE WHEN seed.task_type = 'LAB_TEST' THEN 202 ELSE 201 END,
       seed.execution_summary, NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'MT202606220001' AS task_no, 'EXAMINATION' AS task_type, 'COMPLETED' AS status, 84001 AS medical_order_id, 80002 AS visit_case_id, 1002 AS registration_id, 1002 AS patient_id, 9101 AS charge_bill_id, 9311 AS payment_record_id, 2003 AS item_id, '十二导联心电图' AS item_name, '心电图采集完成，等待医生确认最终报告。' AS execution_summary
    UNION ALL SELECT 1002, 'MT202606220002', 'LAB_TEST', 'FINAL_RESULT_CONFIRMED', 84002, 80003, 1003, 1003, 9102, 9312, 2103, '肝肾功能', '样本检测完成，结果已由检验医生确认。'
    UNION ALL SELECT 1003, 'MT202606220003', 'LAB_TEST', 'IN_PROGRESS', 84004, 80005, 1006, 1006, 9104, 9314, 2101, '血常规', '样本已上机检测。'
    UNION ALL SELECT 1004, 'MT202606220004', 'EXAMINATION', 'MANUAL_CLOSED', 84003, 80003, 1003, 1003, 9103, 9313, 2004, '腹部超声', '患者申请退费，任务已人工关闭等待退款处理。'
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
    SELECT 1101 AS id, 1001 AS task_id, 'AI 辅助提示：窦性心律，未见急性 ST 段抬高，需结合胸痛病史复核。' AS report_content, 71001 AS ai_record_id, 'AIR-SEED-EXAM-1001' AS ai_record_no, 'EXAMINATION_REPORT_ASSIST' AS ai_scenario, '{"impression":"窦性心律，未见急性 ST 段抬高","doctorReviewRequired":true}' AS structured_result_json, 'READY_FOR_REVIEW' AS status, NULL AS review_comment, NULL AS reviewed_by_staff_id, NULL AS reviewed_at
    UNION ALL SELECT 1102, 1002, 'AI 辅助提示：肝肾功能主要指标未见明显异常。', 71002, 'AIR-SEED-LAB-1002', 'LAB_REPORT_ASSIST', '{"summary":"肝肾功能主要指标未见明显异常","doctorReviewRequired":true}', 'ADOPTED', '检验医生复核一致', 202, NOW() - INTERVAL 20 MINUTE
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_preliminary_report existing WHERE existing.id = seed.id);

INSERT INTO final_result (
    id, task_id, result_content, conclusion, confirmed_by_staff_id, confirmed_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.task_id, seed.result_content, seed.conclusion, seed.confirmed_by_staff_id, seed.confirmed_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1201 AS id, 1002 AS task_id, 'ALT 23U/L，AST 21U/L，肌酐 72umol/L，尿素 5.2mmol/L。' AS result_content, '肝肾功能主要指标未见明显异常。' AS conclusion, 202 AS confirmed_by_staff_id, NOW() - INTERVAL 18 MINUTE AS confirmed_at
) seed
WHERE NOT EXISTS (SELECT 1 FROM final_result existing WHERE existing.id = seed.id OR existing.task_id = seed.task_id);

INSERT INTO image_ai_analysis_record (
    id, task_id, image_id, finding_text, risk_level, confidence, overlay_json, overlay_schema_version,
    overlay_coordinate_system, source, review_status, ai_record_id, ai_record_no, structured_result_json,
    review_comment, reviewed_by_staff_id, reviewed_at, created_at, updated_at, created_by, updated_by, version
)
SELECT 1301, 1001, 'img-ecg-1001', '心电图波形未提示急性 ST 段抬高，建议结合肌钙蛋白及症状复核。', 'LOW', '0.86',
       '{"coordinateSystem":"NORMALIZED","boxes":[{"label":"ST segment","x":0.28,"y":0.42,"w":0.18,"h":0.06}],"checksum":"seed-image-ai-1001"}',
       '1.0', 'NORMALIZED', 'ai-service', 'READY_FOR_REVIEW', 71003, 'AIR-SEED-IMAGE-1001',
       '{"findings":["未见急性 ST 段抬高"],"riskLevel":"LOW","doctorReviewRequired":true}', NULL, NULL, NULL,
       NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM image_ai_analysis_record WHERE id = 1301);

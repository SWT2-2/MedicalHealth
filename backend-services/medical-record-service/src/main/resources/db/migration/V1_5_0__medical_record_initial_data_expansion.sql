INSERT INTO medical_record_draft (
    id, draft_no, visit_case_id, patient_id, doctor_staff_id, department_id, ai_record_id, ai_stream_session_id,
    status, chief_complaint, present_illness, past_history, physical_exam, auxiliary_exam_summary,
    treatment_summary, diagnosis, treatment_advice, source_snapshot, rag_hit, ai_degraded, final_written_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.draft_no, seed.visit_case_id, seed.patient_id, seed.doctor_staff_id, seed.department_id,
       seed.ai_record_id, seed.ai_stream_session_id, seed.status, seed.chief_complaint, seed.present_illness,
       seed.past_history, seed.physical_exam, seed.auxiliary_exam_summary, seed.treatment_summary, seed.diagnosis,
       seed.treatment_advice, seed.source_snapshot, TRUE, FALSE, seed.final_written_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1001 AS id, 'MRD202606220001' AS draft_no, 80002 AS visit_case_id, 1002 AS patient_id, 102 AS doctor_staff_id, 102 AS department_id, 'AIR-SEED-MR-80002' AS ai_record_id, 'AIS-SEED-80002' AS ai_stream_session_id, 'READY' AS status, '胸闷心悸半天' AS chief_complaint, '胸闷伴心悸，既往高血压。' AS present_illness, '高血压病史 3 年。' AS past_history, '血压偏高，心率 96 次/分。' AS physical_exam, '心电图待复核。' AS auxiliary_exam_summary, '暂未处置。' AS treatment_summary, '胸痛待查' AS diagnosis, '完善心电图和必要时心肌损伤标志物，医生复核后决定处方。' AS treatment_advice, '{"visitCaseId":80002,"source":"seed-clinical-flow"}' AS source_snapshot, NOW() - INTERVAL 15 MINUTE AS final_written_at
    UNION ALL SELECT 1002, 'MRD202606220002', 80004, 1005, 106, 106, 'AIR-SEED-MR-80004', 'AIS-SEED-80004', 'CONFIRMED', '鼻塞咽痛五天', '鼻塞流涕、咽痛，无呼吸困难。', '慢性鼻炎史。', '咽部轻度充血。', '无特殊检查。', '完成鼻喷剂和含片用药交代。', '慢性鼻炎急性加重', '按医嘱用药，症状加重及时复诊。', '{"visitCaseId":80004,"source":"seed-clinical-flow"}', NOW() - INTERVAL 70 MINUTE
    UNION ALL SELECT 1003, 'MRD202606220003', 80005, 1006, 104, 104, 'AIR-SEED-MR-80005', 'AIS-SEED-80005', 'CONFIRMED', '儿童发热咳嗽两天', '发热伴咳嗽，无喘憋。', '否认药物过敏史。', '咽红，肺部未闻及明显湿啰音。', '血常规已申请，雾化处置已完成。', '完成雾化吸入，患儿耐受。', '急性上呼吸道感染', '家庭观察，按医嘱退热补液，必要时复诊。', '{"visitCaseId":80005,"source":"seed-clinical-flow"}', NOW() - INTERVAL 25 MINUTE
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_record_draft existing WHERE existing.id = seed.id OR existing.draft_no = seed.draft_no);

INSERT INTO medical_record (
    id, record_no, draft_id, visit_case_id, patient_id, doctor_staff_id, department_id, status, chief_complaint,
    present_illness, past_history, physical_exam, auxiliary_exam_summary, treatment_summary, diagnosis,
    treatment_advice, confirmed_by_staff_id, confirmed_at, patient_name, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.record_no, seed.draft_id, seed.visit_case_id, seed.patient_id, seed.doctor_staff_id,
       seed.department_id, seed.status, seed.chief_complaint, seed.present_illness, seed.past_history,
       seed.physical_exam, seed.auxiliary_exam_summary, seed.treatment_summary, seed.diagnosis,
       seed.treatment_advice, seed.doctor_staff_id, seed.confirmed_at, seed.patient_name,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1101 AS id, 'MR202606220001' AS record_no, 1002 AS draft_id, 80004 AS visit_case_id, 1005 AS patient_id, 106 AS doctor_staff_id, 106 AS department_id, 'CONFIRMED' AS status, '鼻塞咽痛五天' AS chief_complaint, '鼻塞流涕、咽痛，无呼吸困难。' AS present_illness, '慢性鼻炎史。' AS past_history, '咽部轻度充血。' AS physical_exam, '无特殊检查。' AS auxiliary_exam_summary, '药房已发药。' AS treatment_summary, '慢性鼻炎急性加重' AS diagnosis, '按医嘱用药，症状加重及时复诊。' AS treatment_advice, NOW() - INTERVAL 60 MINUTE AS confirmed_at, '孙强' AS patient_name
    UNION ALL SELECT 1102, 'MR202606220002', 1003, 80005, 1006, 104, 104, 'ARCHIVED', '儿童发热咳嗽两天', '发热伴咳嗽，无喘憋。', '否认药物过敏史。', '咽红，肺部未闻及明显湿啰音。', '血常规已申请，雾化处置已完成。', '完成雾化吸入，患儿耐受。', '急性上呼吸道感染', '家庭观察，按医嘱退热补液，必要时复诊。', NOW() - INTERVAL 20 MINUTE, '周雨'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_record existing WHERE existing.id = seed.id OR existing.record_no = seed.record_no OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO case_archive_readiness (
    id, visit_case_id, payment_completed, refund_in_progress, medical_tech_result_completed, treatment_completed,
    dispense_completed, source_snapshot, last_fact_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.visit_case_id, seed.payment_completed, seed.refund_in_progress, seed.medical_tech_result_completed,
       seed.treatment_completed, seed.dispense_completed, seed.source_snapshot, NOW(), NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1201 AS id, 80004 AS visit_case_id, TRUE AS payment_completed, FALSE AS refund_in_progress, TRUE AS medical_tech_result_completed, TRUE AS treatment_completed, TRUE AS dispense_completed, '{"billing":"PAID","pharmacy":"DISPENSED"}' AS source_snapshot
    UNION ALL SELECT 1202, 80005, TRUE, FALSE, TRUE, TRUE, FALSE, '{"billing":"PAID","treatment":"COMPLETED","medicalTech":"IN_PROGRESS"}'
    UNION ALL SELECT 1203, 80003, FALSE, TRUE, FALSE, FALSE, FALSE, '{"billing":"UNPAID","refund":"APPLIED"}'
) seed
WHERE NOT EXISTS (SELECT 1 FROM case_archive_readiness existing WHERE existing.id = seed.id OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO case_archive (
    id, archive_no, visit_case_id, medical_record_id, patient_id, doctor_staff_id, status, blocking_json, warning_json,
    archived_by_staff_id, archived_at, created_at, updated_at, created_by, updated_by, version
)
SELECT 1301, 'ARCH202606220001', 80005, 1102, 1006, 104, 'ARCHIVED', '[]',
       '[{"code":"FOLLOW_UP_RECOMMENDED","message":"建议三日内根据血常规结果复诊。"}]',
       104, NOW() - INTERVAL 10 MINUTE, NOW(), NOW(), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM case_archive WHERE id = 1301 OR archive_no = 'ARCH202606220001' OR visit_case_id = 80005);


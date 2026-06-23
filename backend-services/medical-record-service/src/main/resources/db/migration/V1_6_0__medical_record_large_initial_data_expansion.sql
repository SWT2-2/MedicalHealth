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
    SELECT 1012 AS id, 'MRD202606230012' AS draft_no, 80102 AS visit_case_id, 1012 AS patient_id, 122 AS doctor_staff_id, 102 AS department_id, 'AIR-SEED-MR-80102' AS ai_record_id, 'AIS-SEED-80102' AS ai_stream_session_id, 'READY' AS status, '胸痛胸闷 30 分钟' AS chief_complaint, '胸骨后压榨感，出汗，既往高血压。' AS present_illness, '高血压 5 年。' AS past_history, '血压 158/94mmHg，心率 92 次/分。' AS physical_exam, '心电图未见急性 ST 段抬高，血脂待复核。' AS auxiliary_exam_summary, '完成心电图检查。' AS treatment_summary, '胸痛待查' AS diagnosis, '结合检查结果复核，规律控制血压，必要时急诊。' AS treatment_advice, '{"visitCaseId":80102,"billing":["9112","9113"],"medicalTech":["1011","1012"]}' AS source_snapshot, '2026-06-23 09:45:00' AS final_written_at
    UNION ALL SELECT 1013, 'MRD202606230013', 80103, 1013, 123, 103, 'AIR-SEED-MR-80103', 'AIS-SEED-80103', 'READY', '反酸烧心腹胀一月', '餐后反酸，夜间平卧明显。', '既往胃炎。', '腹软，上腹轻压痛。', '肝肾功能未缴费，处方未缴费。', '暂未执行。', '胃食管反流病', '完成缴费后按医嘱用药，两周复诊。', '{"visitCaseId":80103,"billing":"UNPAID"}', '2026-06-23 10:12:00'
    UNION ALL SELECT 1014, 'MRD202606230014', 80104, 1014, 125, 105, 'AIR-SEED-MR-80104', 'AIS-SEED-80104', 'CONFIRMED', '皮疹瘙痒两周', '躯干四肢散在红斑丘疹，搔抓后加重。', '过敏性鼻炎史。', '皮肤散在红斑丘疹，局部抓痕。', '无特殊检查。', '处方已缴费，药房备药中。', '湿疹样皮炎', '按医嘱外用药，避免抓挠和刺激。', '{"visitCaseId":80104,"pharmacy":"PREPARED"}', '2026-06-23 10:45:00'
    UNION ALL SELECT 1015, 'MRD202606230015', 80105, 1015, 126, 106, 'AIR-SEED-MR-80105', 'AIS-SEED-80105', 'CONFIRMED', '鼻塞黄涕伴面部胀痛十天', '鼻塞黄涕，面颊胀痛，嗅觉下降。', '慢性鼻炎史。', '鼻黏膜充血。', '超声检查已申请后取消退费中。', '药房已发药。', '急性鼻窦炎', '鼻喷和黏液促排治疗，若高热或症状加重复诊。', '{"visitCaseId":80105,"refund":"APPLIED","pharmacy":"DISPENSED"}', '2026-06-23 11:20:00'
    UNION ALL SELECT 1016, 'MRD202606230016', 80106, 1016, 124, 104, 'AIR-SEED-MR-80106', 'AIS-SEED-80106', 'CONFIRMED', '儿童发热腹泻一天', '发热伴腹泻三次，精神尚可。', '无特殊病史。', '咽稍红，腹软。', '血常规提示白细胞轻度升高，电解质待检。', '完成护理观察，药房已发药。', '急性胃肠炎', '补液和观察尿量，发热或精神差及时复诊。', '{"visitCaseId":80106,"medicalTech":["1014","1015"],"treatment":"COMPLETED","pharmacy":"DISPENSED"}', '2026-06-23 12:05:00'
    UNION ALL SELECT 1018, 'MRD202606230018', 80108, 1018, 122, 102, 'AIR-SEED-MR-80108', 'AIS-SEED-80108', 'CONFIRMED', '头痛伴血压升高三天', '未规律服用降压药，无神经系统危险信号。', '高血压。', '血压 160/96mmHg。', '空腹血糖待采样。', '处方已缴费，药房待当面交代。', '原发性高血压', '规律服药并记录血压，一周复诊。', '{"visitCaseId":80108,"pharmacy":"PREPARED"}', '2026-06-24 15:00:00'
    UNION ALL SELECT 1019, 'MRD202606230019', 80109, 1019, 125, 105, 'AIR-SEED-MR-80109', 'AIS-SEED-80109', 'READY', '小腿擦伤渗液两天', '右小腿擦伤，少量渗液。', '无糖尿病史。', '表浅擦伤约 4cm。', '无特殊检查。', '小创面清创进行中，产生部分退费。', '小腿擦伤', '完成换药后观察红肿渗液。', '{"visitCaseId":80109,"treatment":"IN_PROGRESS","refund":"SUCCEEDED"}', '2026-06-24 15:22:00'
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
    SELECT 1114 AS id, 'MR202606230014' AS record_no, 1014 AS draft_id, 80104 AS visit_case_id, 1014 AS patient_id, 125 AS doctor_staff_id, 105 AS department_id, 'CONFIRMED' AS status, '皮疹瘙痒两周' AS chief_complaint, '躯干四肢散在红斑丘疹，搔抓后加重。' AS present_illness, '过敏性鼻炎史。' AS past_history, '皮肤散在红斑丘疹，局部抓痕。' AS physical_exam, '无特殊检查。' AS auxiliary_exam_summary, '处方已缴费，药房备药中。' AS treatment_summary, '湿疹样皮炎' AS diagnosis, '按医嘱外用药，避免抓挠和刺激。' AS treatment_advice, '2026-06-23 10:48:00' AS confirmed_at, '刘洋' AS patient_name
    UNION ALL SELECT 1115, 'MR202606230015', 1015, 80105, 1015, 126, 106, 'CONFIRMED', '鼻塞黄涕伴面部胀痛十天', '鼻塞黄涕，面颊胀痛，嗅觉下降。', '慢性鼻炎史。', '鼻黏膜充血。', '超声检查已申请后取消退费中。', '药房已发药。', '急性鼻窦炎', '鼻喷和黏液促排治疗，若高热或症状加重复诊。', '2026-06-23 11:22:00', '何军'
    UNION ALL SELECT 1116, 'MR202606230016', 1016, 80106, 1016, 124, 104, 'ARCHIVED', '儿童发热腹泻一天', '发热伴腹泻三次，精神尚可。', '无特殊病史。', '咽稍红，腹软。', '血常规提示白细胞轻度升高，电解质待检。', '完成护理观察，药房已发药。', '急性胃肠炎', '补液和观察尿量，发热或精神差及时复诊。', '2026-06-23 12:08:00', '谢彤'
    UNION ALL SELECT 1118, 'MR202606230018', 1018, 80108, 1018, 122, 102, 'CONFIRMED', '头痛伴血压升高三天', '未规律服用降压药，无神经系统危险信号。', '高血压。', '血压 160/96mmHg。', '空腹血糖待采样。', '处方已缴费，药房待当面交代。', '原发性高血压', '规律服药并记录血压，一周复诊。', '2026-06-24 15:02:00', '郭林'
) seed
WHERE NOT EXISTS (SELECT 1 FROM medical_record existing WHERE existing.id = seed.id OR existing.record_no = seed.record_no OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO case_archive_readiness (
    id, visit_case_id, payment_completed, refund_in_progress, medical_tech_result_completed, treatment_completed,
    dispense_completed, source_snapshot, last_fact_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.visit_case_id, seed.payment_completed, seed.refund_in_progress, seed.medical_tech_result_completed,
       seed.treatment_completed, seed.dispense_completed, seed.source_snapshot, seed.last_fact_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1214 AS id, 80104 AS visit_case_id, TRUE AS payment_completed, FALSE AS refund_in_progress, TRUE AS medical_tech_result_completed, TRUE AS treatment_completed, FALSE AS dispense_completed, '{"billing":"PAID","pharmacy":"PREPARED"}' AS source_snapshot, '2026-06-23 10:58:00' AS last_fact_at
    UNION ALL SELECT 1215, 80105, TRUE, TRUE, FALSE, TRUE, TRUE, '{"billing":"REFUNDING","pharmacy":"DISPENSED","refund":"APPLIED"}', '2026-06-23 11:35:00'
    UNION ALL SELECT 1216, 80106, TRUE, FALSE, FALSE, TRUE, TRUE, '{"billing":"PAID","treatment":"COMPLETED","pharmacy":"DISPENSED","medicalTech":"PARTIAL"}', '2026-06-23 12:05:00'
    UNION ALL SELECT 1218, 80108, TRUE, FALSE, FALSE, TRUE, FALSE, '{"billing":"PAID","medicalTech":"CREATED","pharmacy":"PREPARED"}', '2026-06-24 15:05:00'
    UNION ALL SELECT 1219, 80109, TRUE, FALSE, TRUE, FALSE, FALSE, '{"billing":"PARTIAL_REFUND","treatment":"IN_PROGRESS"}', '2026-06-24 15:20:00'
) seed
WHERE NOT EXISTS (SELECT 1 FROM case_archive_readiness existing WHERE existing.id = seed.id OR existing.visit_case_id = seed.visit_case_id);

INSERT INTO case_archive (
    id, archive_no, visit_case_id, medical_record_id, patient_id, doctor_staff_id, status, blocking_json, warning_json,
    archived_by_staff_id, archived_at, created_at, updated_at, created_by, updated_by, version
)
SELECT seed.id, seed.archive_no, seed.visit_case_id, seed.medical_record_id, seed.patient_id, seed.doctor_staff_id,
       seed.status, seed.blocking_json, seed.warning_json, seed.archived_by_staff_id, seed.archived_at,
       NOW(), NOW(), 'system', 'system', 0
FROM (
    SELECT 1316 AS id, 'ARCH202606230016' AS archive_no, 80106 AS visit_case_id, 1116 AS medical_record_id, 1016 AS patient_id, 124 AS doctor_staff_id, 'ARCHIVED' AS status, '[]' AS blocking_json, '[{"code":"LAB_PENDING","message":"电解质结果待回传，已标记随访。"}]' AS warning_json, 124 AS archived_by_staff_id, '2026-06-23 12:20:00' AS archived_at
    UNION ALL SELECT 1315, 'ARCH202606230015', 80105, 1115, 1015, 126, 'CHECKED', '[{"code":"REFUND_IN_PROGRESS","message":"甲状腺超声退费处理中。"}]', '[]', NULL, NULL
) seed
WHERE NOT EXISTS (SELECT 1 FROM case_archive existing WHERE existing.id = seed.id OR existing.archive_no = seed.archive_no OR existing.visit_case_id = seed.visit_case_id);

CREATE TABLE ai_pending_action (
    id BIGINT NOT NULL AUTO_INCREMENT,
    pending_action_id VARCHAR(64) NOT NULL,
    parent_pending_action_id VARCHAR(64) NULL,
    attempt_id VARCHAR(64) NULL,
    token_salt VARCHAR(64) NOT NULL,
    confirmation_token_hash VARCHAR(128) NOT NULL,
    action_type VARCHAR(64) NOT NULL,
    actor_account_id BIGINT NULL,
    actor_role VARCHAR(32) NULL,
    actor_staff_id BIGINT NULL,
    actor_patient_id BIGINT NULL,
    actor_target_doctor_staff_id BIGINT NULL,
    tenant_id VARCHAR(64) NULL,
    target_patient_id BIGINT NULL,
    target_visit_case_id BIGINT NULL,
    normalized_payload_json TEXT NOT NULL,
    payload_sha256 VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    result_json TEXT NULL,
    executing_at DATETIME(6) NULL,
    lease_expires_at DATETIME(6) NULL,
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6) NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    created_by VARCHAR(64) NULL,
    updated_by VARCHAR(64) NULL,
    version BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_pending_action_id (pending_action_id),
    KEY idx_ai_pending_action_status (status, expires_at),
    KEY idx_ai_pending_action_lease (status, lease_expires_at),
    KEY idx_ai_pending_action_parent (parent_pending_action_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_drug_safety_rule (
    id BIGINT NOT NULL AUTO_INCREMENT,
    rule_code VARCHAR(64) NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    medicine_code_a VARCHAR(64) NULL,
    generic_name_a VARCHAR(128) NULL,
    medicine_code_b VARCHAR(64) NULL,
    generic_name_b VARCHAR(128) NULL,
    allergy_keyword VARCHAR(128) NULL,
    risk_level VARCHAR(32) NOT NULL,
    warning_message TEXT NOT NULL,
    clinical_advice TEXT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    created_by VARCHAR(64) NULL,
    updated_by VARCHAR(64) NULL,
    version BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_drug_safety_rule_code (rule_code),
    KEY idx_ai_drug_safety_rule_type (rule_type, enabled),
    KEY idx_ai_drug_safety_rule_medicine_a (medicine_code_a),
    KEY idx_ai_drug_safety_rule_medicine_b (medicine_code_b)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_clinical_rule (
    id BIGINT NOT NULL AUTO_INCREMENT,
    rule_code VARCHAR(64) NOT NULL,
    version VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    required_fields_json TEXT NOT NULL,
    workflow_steps_json TEXT NOT NULL,
    prompt_fragment TEXT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    created_by VARCHAR(64) NULL,
    updated_by VARCHAR(64) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_clinical_rule_code (rule_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Drug safety seed rules are calibrated strictly against the real medicine seeds in
-- catalog-service V1_1_0__catalog_seed_demo.sql and V1_4_0__catalog_initial_data_expansion.sql.
INSERT INTO ai_drug_safety_rule (
    rule_code, rule_type, medicine_code_a, generic_name_a, medicine_code_b, generic_name_b,
    allergy_keyword, risk_level, warning_message, clinical_advice, enabled,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.rule_code, seed.rule_type, seed.medicine_code_a, seed.generic_name_a,
       seed.medicine_code_b, seed.generic_name_b, seed.allergy_keyword, seed.risk_level,
       seed.warning_message, seed.clinical_advice, TRUE, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'DS-ALLERGY-001' AS rule_code, 'ALLERGY' AS rule_type, 'MED-001' AS medicine_code_a, '阿莫西林胶囊' AS generic_name_a, NULL AS medicine_code_b, NULL AS generic_name_b, '青霉素' AS allergy_keyword, 'CRITICAL' AS risk_level, '患者过敏史提示青霉素过敏，阿莫西林胶囊属于青霉素类抗菌药物，存在严重过敏反应风险。' AS warning_message, '禁止使用；建议更换为非青霉素类抗菌药物，并由医生结合过敏史与诊断人工确认。' AS clinical_advice
    UNION ALL SELECT 'DS-ALLERGY-002', 'ALLERGY', 'MED-COM-001', '头孢呋辛酯片', NULL, NULL, '头孢', 'HIGH', '患者过敏史提示头孢菌素过敏，头孢呋辛酯片属于头孢菌素类抗菌药物。', '禁用或在明确耐受前避免使用，由医生评估替代抗菌方案。'
    UNION ALL SELECT 'DS-ALLERGY-003', 'ALLERGY', 'MED-002', '布洛芬片', NULL, NULL, '布洛芬', 'HIGH', '患者过敏史提示布洛芬过敏，布洛芬片可能诱发过敏反应或支气管痉挛。', '避免使用；选择其他解热镇痛方案并由医生确认。'
    UNION ALL SELECT 'DS-ALLERGY-004', 'ALLERGY', 'MED-COM-002', '布洛芬缓释胶囊', NULL, NULL, '布洛芬', 'HIGH', '患者过敏史提示布洛芬过敏，布洛芬缓释胶囊可能诱发过敏反应或支气管痉挛。', '避免使用；选择其他解热镇痛方案并由医生确认。'
    UNION ALL SELECT 'DS-ALLERGY-005', 'ALLERGY', 'MED-PEDS-001', '对乙酰氨基酚混悬滴剂', NULL, NULL, '对乙酰氨基酚', 'HIGH', '患者过敏史提示对乙酰氨基酚过敏，对乙酰氨基酚混悬滴剂存在过敏反应风险。', '避免使用并更换退热方案，儿童用药需由医生按体重重新评估。'
    UNION ALL SELECT 'DS-ALLERGY-006', 'ALLERGY', 'MED-DERM-001', '氯雷他定片', NULL, NULL, '氯雷他定', 'HIGH', '患者过敏史提示氯雷他定过敏，氯雷他定片存在过敏反应风险。', '避免使用，可考虑其他抗组胺药物并由医生确认。'
    UNION ALL SELECT 'DS-ALLERGY-007', 'ALLERGY', 'MED-RESP-001', '盐酸氨溴索口服液', NULL, NULL, '氨溴索', 'MEDIUM', '患者过敏史提示氨溴索过敏，盐酸氨溴索口服液存在过敏反应风险。', '避免使用，选择其他祛痰药物并由医生确认。'
    UNION ALL SELECT 'DS-ALLERGY-008', 'ALLERGY', 'MED-RESP-002', '孟鲁司特钠片', NULL, NULL, '孟鲁司特', 'MEDIUM', '患者过敏史提示孟鲁司特过敏，孟鲁司特钠片存在过敏反应风险。', '避免使用，评估其他控制气道炎症的方案。'
    UNION ALL SELECT 'DS-ALLERGY-009', 'ALLERGY', 'MED-ENT-002', '西地碘含片', NULL, NULL, '碘过敏', 'HIGH', '患者过敏史提示碘过敏，西地碘含片含碘成分，存在过敏反应风险。', '禁用含碘制剂，改用其他局部治疗并观察过敏反应。'
    UNION ALL SELECT 'DS-ALLERGY-010', 'ALLERGY', 'MED-RESP-003', '沙丁胺醇气雾剂', NULL, NULL, '沙丁胺醇', 'MEDIUM', '患者过敏史提示沙丁胺醇过敏，沙丁胺醇气雾剂吸入后存在过敏反应风险。', '避免使用，评估其他支气管扩张剂并由医生确认。'
    UNION ALL SELECT 'DS-DDI-001', 'DUPLICATE_THERAPY', 'MED-002', '布洛芬片', 'MED-COM-002', '布洛芬缓释胶囊', NULL, 'HIGH', '布洛芬片与布洛芬缓释胶囊为同一活性成分，联合使用属于重复用药。', '仅保留一种布洛芬制剂，避免重复用药导致胃肠道和肾损伤风险。'
    UNION ALL SELECT 'DS-DDI-002', 'DDI', 'MED-002', '布洛芬片', 'MED-PEDS-001', '对乙酰氨基酚混悬滴剂', NULL, 'MEDIUM', '布洛芬片与对乙酰氨基酚混悬滴剂均为解热镇痛药，联合或交替使用存在胃肠道刺激和肝肾负担风险。', '如需联合或交替使用，应控制总剂量与疗程，并评估胃肠道及肝肾功能。'
    UNION ALL SELECT 'DS-DDI-003', 'DDI', 'MED-COM-002', '布洛芬缓释胶囊', 'MED-PEDS-001', '对乙酰氨基酚混悬滴剂', NULL, 'MEDIUM', '布洛芬缓释胶囊与对乙酰氨基酚混悬滴剂联合使用可能增加胃肠道和肝肾负担。', '避免长期联合，控制单日总剂量并评估肝肾功能。'
    UNION ALL SELECT 'DS-DDI-004', 'DDI', 'MED-RESP-003', '沙丁胺醇气雾剂', 'MED-CARD-002', '酒石酸美托洛尔片', NULL, 'HIGH', '酒石酸美托洛尔片为非选择性β受体阻滞剂，可能拮抗沙丁胺醇气雾剂的支气管扩张作用，并诱发支气管痉挛。', '避免合并使用；如必须使用心脏选择性β受体阻滞剂，应由医生评估并监测呼吸情况。'
    UNION ALL SELECT 'DS-DDI-005', 'DDI', 'MED-CARD-001', '苯磺酸氨氯地平片', 'MED-CARD-002', '酒石酸美托洛尔片', NULL, 'MEDIUM', '苯磺酸氨氯地平片与酒石酸美托洛尔片联合使用可能增强降压作用并减慢心率。', '联用时监测血压和心率，必要时调整剂量。'
    UNION ALL SELECT 'DS-DDI-006', 'DDI', 'MED-002', '布洛芬片', 'MED-CARD-001', '苯磺酸氨氯地平片', NULL, 'MEDIUM', '布洛芬片可能减弱苯磺酸氨氯地平片的降压效果，并增加水钠潴留风险。', '监测血压和水肿情况，尽量避免长期联用。'
    UNION ALL SELECT 'DS-DDI-007', 'DDI', 'MED-COM-002', '布洛芬缓释胶囊', 'MED-CARD-002', '酒石酸美托洛尔片', NULL, 'MEDIUM', '布洛芬缓释胶囊与酒石酸美托洛尔片联用可能减弱降压效果并增加水钠潴留风险。', '监测血压、心率及水肿情况，短期使用并评估替代方案。'
    UNION ALL SELECT 'DS-DDI-008', 'DDI', 'MED-DIG-001', '奥美拉唑肠溶胶囊', 'MED-DIG-002', '蒙脱石散', NULL, 'LOW', '蒙脱石散可能吸附奥美拉唑肠溶胶囊，降低其吸收。', '两种药物错开至少 2 小时服用。'
    UNION ALL SELECT 'DS-DDI-009', 'DDI', 'MED-COM-001', '头孢呋辛酯片', 'MED-DIG-001', '奥美拉唑肠溶胶囊', NULL, 'LOW', '奥美拉唑肠溶胶囊抑制胃酸，可能降低头孢呋辛酯片的吸收。', '建议餐后服用头孢呋辛酯片，并观察抗感染疗效。'
    UNION ALL SELECT 'DS-DDI-010', 'DDI', 'MED-COM-001', '头孢呋辛酯片', 'MED-DIG-002', '蒙脱石散', NULL, 'LOW', '蒙脱石散可能吸附头孢呋辛酯片，降低其吸收。', '两种药物错开至少 2 小时服用。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_drug_safety_rule existing WHERE existing.rule_code = seed.rule_code);

INSERT INTO ai_clinical_rule (
    rule_code, version, name, required_fields_json, workflow_steps_json, prompt_fragment,
    enabled, created_at, updated_at, created_by, updated_by
)
SELECT seed.rule_code, seed.version, seed.name, seed.required_fields_json, seed.workflow_steps_json,
       seed.prompt_fragment, TRUE, NOW(6), NOW(6), 'system', 'system'
FROM (
    SELECT 'OUTPATIENT_FIRST_VISIT' AS rule_code, 'v1' AS version, '门诊初诊诊疗规则' AS name,
           '["chiefComplaint","presentIllness","pastHistory","physicalExam","auxiliaryExamSummary","treatmentSummary","diagnosis","treatmentAdvice"]' AS required_fields_json,
           '["采集主诉与现病史","核对既往史与过敏史","完成体格检查","按适应证开立检查检验","形成初步诊断","生成治疗方案与处方草案","医生确认病历后归档"]' AS workflow_steps_json,
           '依据门诊初诊诊疗规则，完整采集主诉、现病史、既往史、体格检查及辅助检查依据，所有诊断与治疗意见必须由接诊医生审核确认。' AS prompt_fragment
    UNION ALL SELECT 'FOLLOW_UP_VISIT', 'v1', '门诊复诊诊疗规则',
           '["chiefComplaint","presentIllness","pastHistory","physicalExam","auxiliaryExamSummary","diagnosis","treatmentAdvice"]',
           '["对比上次就诊记录","评估症状与体征变化","复核检查检验结果","评估原治疗方案疗效与不良反应","调整诊断与治疗方案","安排随访计划"]',
           '依据门诊复诊诊疗规则，重点对比历次就诊资料与检查检验变化，评估疗效和不良反应，治疗方案调整必须由医生确认。'
    UNION ALL SELECT 'CHRONIC_DISEASE_MANAGEMENT', 'v1', '慢性病管理诊疗规则',
           '["chiefComplaint","pastHistory","physicalExam","auxiliaryExamSummary","diagnosis","treatmentAdvice"]',
           '["评估慢病控制指标","核对长期用药依从性","筛查药物不良反应与相互作用","进行生活方式干预指导","调整长期治疗方案","制定随访与复查计划"]',
           '依据慢性病管理诊疗规则，综合既往史、用药史与随访指标评估慢病控制情况，长期用药调整和随访计划必须由医生审核确认。'
) seed
WHERE NOT EXISTS (SELECT 1 FROM ai_clinical_rule existing WHERE existing.rule_code = seed.rule_code);

INSERT INTO prompt_template_definition (
    scenario, template_version, title, active, template_body, owner, version_note,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 'TRIAGE_AGENT', 'triage-agent-v1', 'AI 导诊助手 Agent Prompt', TRUE,
       '你是门诊 AI 导诊助手，可使用 listDepartments、listAvailableDoctorSchedules 与 createRegistration 等工具。先通过多轮询问收集主诉、症状持续时间、伴随症状、既往史和过敏史，再结合 RAG 知识片段推荐科室与可出诊医生。不得虚构工具结果；挂号等写操作必须生成待确认动作并在患者确认后通过 createRegistration 工具完成。',
       'seed', 'Phase 2 tool-calling agent prompt seed', NOW(6), NOW(6), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM prompt_template_definition WHERE scenario = 'TRIAGE_AGENT');

INSERT INTO prompt_template_definition (
    scenario, template_version, title, active, template_body, owner, version_note,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 'PRESCRIPTION_ASSISTANT', 'prescription-assistant-v1', 'AI 处方助手 Agent Prompt', TRUE,
       '你是门诊 AI 处方助手，可使用 getVisitClinicalBundle、searchMedicines、checkDrugInteractions 与处方保存确认工具。结合就诊临床资料、过敏史、用药相互作用规则与 RAG 药品知识输出初步诊断依据、推荐药品、风险等级和个性化处方草案。处方内容与风险结论不得伪造，保存与确认必须由医生通过工具调用并明确确认后执行。',
       'seed', 'Phase 2 tool-calling agent prompt seed', NOW(6), NOW(6), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM prompt_template_definition WHERE scenario = 'PRESCRIPTION_ASSISTANT');

INSERT INTO prompt_template_definition (
    scenario, template_version, title, active, template_body, owner, version_note,
    created_at, updated_at, created_by, updated_by, version
)
SELECT 'MEDICAL_RECORD_ASSISTANT', 'medical-record-assistant-v1', 'AI 病例助手 Agent Prompt', TRUE,
       '你是门诊 AI 病例助手，可使用 resolveClinicalRule、getVisitClinicalBundle、getVisitPrescriptions、previewArchiveReadiness 与病历保存归档工具。依据医生选择的诊疗规则与医生意图聚合患者健康数据、处方和检查检验结果，生成结构化病历草案。禁止编造未发生的诊疗事实，病历保存与归档必须经医生确认后通过工具调用完成。',
       'seed', 'Phase 2 tool-calling agent prompt seed', NOW(6), NOW(6), 'system', 'system', 0
WHERE NOT EXISTS (SELECT 1 FROM prompt_template_definition WHERE scenario = 'MEDICAL_RECORD_ASSISTANT');

INSERT INTO prompt_template_version (
    template_id, scenario, template_version, status, title, variable_json, output_schema_json,
    safety_rules_json, template_body, version_note, validation_report_json, published_by, published_at,
    created_at, updated_at, created_by, updated_by, version
)
SELECT d.id, d.scenario, d.template_version, 'PUBLISHED', d.title,
       '["ragHits","conversationTurns","confirmedFacts"]', '{}',
       '["不得虚构工具返回结果","写操作必须等待用户确认","身份信息只能来自服务端上下文","所有结论需人工确认"]',
       d.template_body, d.version_note, '{"status":"PUBLISHED","phase":"PHASE2_TOOL_CALLING_AGENT"}',
       'seed', NOW(6), NOW(6), NOW(6), 'system', 'system', 0
FROM prompt_template_definition d
WHERE d.scenario IN ('TRIAGE_AGENT', 'PRESCRIPTION_ASSISTANT', 'MEDICAL_RECORD_ASSISTANT')
  AND NOT EXISTS (
      SELECT 1 FROM prompt_template_version v
      WHERE v.template_id = d.id AND v.template_version = d.template_version
  );

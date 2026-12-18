-- Phase 1 TCM RAG Fusion: Pharmacopoeia 2025 deterministic TCM compatibility rules
-- calibrated strictly against MED-TCM-001..MED-TCM-016 in catalog-service V1_7_0.

INSERT INTO ai_drug_safety_rule (
    rule_code, rule_type, medicine_code_a, generic_name_a, medicine_code_b, generic_name_b,
    allergy_keyword, risk_level, warning_message, clinical_advice, enabled,
    created_at, updated_at, created_by, updated_by, version
)
SELECT seed.rule_code, seed.rule_type, seed.medicine_code_a, seed.generic_name_a,
       seed.medicine_code_b, seed.generic_name_b, seed.allergy_keyword, seed.risk_level,
       seed.warning_message, seed.clinical_advice, TRUE, NOW(6), NOW(6), 'system', 'system', 0
FROM (
    SELECT 'TCM-DDI-001' AS rule_code, 'DDI' AS rule_type,
           'MED-TCM-001' AS medicine_code_a, '川贝母' AS generic_name_a,
           'MED-TCM-002' AS medicine_code_b, '炮附片' AS generic_name_b,
           NULL AS allergy_keyword, 'CRITICAL' AS risk_level,
           '中药十八反配伍禁忌：川贝母不宜与附子（炮附片）同用（《中国药典》2025年版一部）。' AS warning_message,
           '禁止同方配伍；请由医生核对辨证并删除冲突饮片或更换替代方案，如需特殊临床处置须人工复核并填写充分理由。' AS clinical_advice
    UNION ALL
    SELECT 'TCM-DDI-002', 'DDI',
           'MED-TCM-003', '法半夏',
           'MED-TCM-002', '炮附片',
           NULL, 'CRITICAL',
           '中药十八反配伍禁忌：半夏（法半夏）不宜与附子（炮附片）同用（《中国药典》2025年版一部）。',
           '禁止同方配伍；请由医生核对辨证并调整饮片组成，如需特殊临床处置须人工复核并填写充分理由。'
) seed
WHERE NOT EXISTS (
    SELECT 1 FROM ai_drug_safety_rule existing WHERE existing.rule_code = seed.rule_code
);

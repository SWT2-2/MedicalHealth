INSERT INTO prompt_template_definition (
    scenario, template_version, title, active, template_body, owner, version_note,
    created_at, updated_at, version
)
SELECT
    'SCHEDULE_SUGGESTION',
    'schedule-suggestion-v1',
    'AI 排班建议 Prompt',
    TRUE,
    '根据科室、医生接诊能力、日期范围、历史就诊量和约束生成门诊排班草案，输出必须由管理员确认后才能应用。',
    'seed',
    'seed published version',
    NOW(),
    NOW(),
    0
WHERE NOT EXISTS (
    SELECT 1 FROM prompt_template_definition
    WHERE scenario = 'SCHEDULE_SUGGESTION' AND template_version = 'schedule-suggestion-v1'
);

INSERT INTO prompt_template_version (
    template_id, scenario, template_version, status, title, variable_json, output_schema_json,
    safety_rules_json, template_body, version_note, validation_report_json, published_by,
    published_at, created_at, updated_at, version
)
SELECT
    id,
    scenario,
    template_version,
    'PUBLISHED',
    title,
    '["departmentId","startDate","endDate","doctorProfileIds","constraints"]',
    '{"type":"object","required":["suggestionType","recommendedSlots","adminReviewRequired"]}',
    '["AI 排班只能生成草案，必须由管理员确认后应用"]',
    template_body,
    'seed published version',
    '{"status":"SEED"}',
    'seed',
    NOW(),
    NOW(),
    NOW(),
    0
FROM prompt_template_definition
WHERE scenario = 'SCHEDULE_SUGGESTION'
  AND template_version = 'schedule-suggestion-v1'
  AND NOT EXISTS (
      SELECT 1 FROM prompt_template_version
      WHERE scenario = 'SCHEDULE_SUGGESTION' AND template_version = 'schedule-suggestion-v1'
  );

ALTER TABLE prompt_template_definition
    ADD COLUMN owner VARCHAR(64) NULL;

ALTER TABLE prompt_template_definition
    ADD COLUMN version_note VARCHAR(512) NULL;

CREATE TABLE prompt_template_version (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    template_id BIGINT NOT NULL,
    scenario VARCHAR(64) NOT NULL,
    template_version VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    title VARCHAR(128) NOT NULL,
    variable_json TEXT,
    output_schema_json TEXT,
    safety_rules_json TEXT,
    template_body TEXT NOT NULL,
    version_note VARCHAR(512),
    validation_report_json TEXT,
    published_by VARCHAR(64),
    published_at DATETIME,
    disabled_at DATETIME,
    rollback_from VARCHAR(32),
    created_at DATETIME,
    updated_at DATETIME,
    created_by VARCHAR(64),
    updated_by VARCHAR(64),
    version BIGINT,
    CONSTRAINT uk_prompt_template_version UNIQUE (template_id, template_version),
    INDEX idx_prompt_template_version_template (template_id),
    INDEX idx_prompt_template_version_status (template_id, status)
);

INSERT INTO prompt_template_version (
    template_id, scenario, template_version, status, title, variable_json, output_schema_json,
    safety_rules_json, template_body, version_note, validation_report_json, published_by,
    published_at, created_at, updated_at, version
)
SELECT
    id, scenario, template_version, 'PUBLISHED', title, '[]', '{}', '[]', template_body,
    'seed published version', '{"status":"SEED"}', 'seed', NOW(), NOW(), NOW(), 0
FROM prompt_template_definition;

UPDATE prompt_template_definition
SET owner = 'seed',
    version_note = 'seed published version'
WHERE owner IS NULL;

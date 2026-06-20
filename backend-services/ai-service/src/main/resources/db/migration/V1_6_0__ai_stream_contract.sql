ALTER TABLE ai_stream_session
    ADD COLUMN business_type VARCHAR(64) NULL;

ALTER TABLE ai_stream_session
    ADD COLUMN business_id VARCHAR(64) NULL;

ALTER TABLE ai_stream_session
    ADD COLUMN patient_id BIGINT NULL;

ALTER TABLE ai_stream_session
    ADD COLUMN operator_staff_id BIGINT NULL;

ALTER TABLE ai_stream_session
    ADD COLUMN cancelled_at DATETIME NULL;

ALTER TABLE ai_stream_session
    ADD COLUMN failure_reason VARCHAR(512) NULL;

ALTER TABLE ai_stream_fragment
    ADD COLUMN event_type VARCHAR(32) NULL;

ALTER TABLE ai_stream_fragment
    ADD COLUMN checksum VARCHAR(64) NULL;

UPDATE ai_stream_fragment
SET event_type = CASE WHEN final_chunk THEN 'final' ELSE 'chunk' END
WHERE event_type IS NULL;

ALTER TABLE ai_stream_fragment
    MODIFY COLUMN event_type VARCHAR(32) NOT NULL;

CREATE INDEX idx_ai_stream_session_business
    ON ai_stream_session (business_type, business_id);

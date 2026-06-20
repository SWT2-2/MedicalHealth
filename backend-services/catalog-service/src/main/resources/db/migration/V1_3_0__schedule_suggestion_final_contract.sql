ALTER TABLE schedule_suggestion_item
    ADD COLUMN item_status varchar(32) NOT NULL DEFAULT 'PENDING';

ALTER TABLE schedule_suggestion_item
    ADD COLUMN conflict_reason varchar(512) NULL;

ALTER TABLE schedule_suggestion_item
    ADD COLUMN ai_reason varchar(512) NULL;

CREATE INDEX idx_schedule_suggestion_item_status
    ON schedule_suggestion_item (draft_id, item_status);

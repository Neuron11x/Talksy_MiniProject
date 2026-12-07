-- =============================================================================
-- Talksy Migration V3
-- Description: Conversation Intelligence — insight persistence, DM AI processing
--              flag, and task linkage to direct messages.
-- =============================================================================

-- 1. Add is_ai_processed flag to direct_messages (mirrors channel_messages)
ALTER TABLE direct_messages
    ADD COLUMN is_ai_processed BOOLEAN NOT NULL DEFAULT FALSE;

-- 2. Add source_dm_id to tasks so AI-created tasks can link to a direct message
--    (source_message_id already links to channel_messages)
ALTER TABLE tasks
    ADD COLUMN source_dm_id BIGINT NULL,
    ADD CONSTRAINT fk_tasks_source_dm FOREIGN KEY (source_dm_id) REFERENCES direct_messages(id) ON DELETE SET NULL;

CREATE INDEX idx_tasks_source_dm ON tasks(source_dm_id);

-- 3. Conversation Insights table
--    Each row represents one extracted insight from a channel or direct message.
--    Both source_channel_message_id and source_dm_id are nullable; exactly one
--    should be set to identify the originating message type.
CREATE TABLE conversation_insights (
    id                        BIGINT AUTO_INCREMENT PRIMARY KEY,

    -- Scope
    workspace_id              BIGINT NOT NULL,

    -- Insight classification
    insight_type              VARCHAR(20)  NOT NULL   -- TASK | DEADLINE | MEETING | EVENT | DECISION | SUMMARY
                              CHECK (insight_type IN ('TASK','DEADLINE','MEETING','EVENT','DECISION','SUMMARY')),

    -- Extracted content
    title                     VARCHAR(500) NOT NULL,
    detail                    TEXT         NULL,       -- structured or free-text supporting detail

    -- Optional resolved entities
    assignee_id               BIGINT       NULL,       -- FK to users (null when unresolved)
    event_date                DATE         NULL,
    event_time                VARCHAR(20)  NULL,       -- e.g. "15:30" or "5 PM"

    -- Confidence
    confidence_score          DECIMAL(4,3) NOT NULL DEFAULT 0.000, -- 0.000–1.000
    confidence_label          VARCHAR(20)  NOT NULL DEFAULT 'LOW',  -- HIGH | MEDIUM | LOW

    -- Source provenance
    source_type               VARCHAR(20)  NOT NULL   -- CHANNEL_MESSAGE | DIRECT_MESSAGE
                              CHECK (source_type IN ('CHANNEL_MESSAGE','DIRECT_MESSAGE')),
    source_channel_message_id BIGINT       NULL,
    source_dm_id              BIGINT       NULL,
    source_quote              TEXT         NULL,       -- verbatim excerpt from the original message
    content_fingerprint       VARCHAR(64)  NULL,       -- SHA-256 of normalised message content for deduplication

    -- Review lifecycle
    review_status             VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
                                                       -- PENDING | ACCEPTED | DISMISSED
    linked_task_id            BIGINT       NULL,       -- populated when a Task was auto-created or accepted
    linked_reminder_id        BIGINT       NULL,

    -- Timestamps
    created_at                TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Foreign keys
    CONSTRAINT fk_ci_workspace     FOREIGN KEY (workspace_id)              REFERENCES workspaces(id)        ON DELETE CASCADE,
    CONSTRAINT fk_ci_assignee      FOREIGN KEY (assignee_id)               REFERENCES users(id)             ON DELETE SET NULL,
    CONSTRAINT fk_ci_channel_msg   FOREIGN KEY (source_channel_message_id) REFERENCES channel_messages(id)  ON DELETE SET NULL,
    CONSTRAINT fk_ci_dm            FOREIGN KEY (source_dm_id)              REFERENCES direct_messages(id)   ON DELETE SET NULL,
    CONSTRAINT fk_ci_task          FOREIGN KEY (linked_task_id)            REFERENCES tasks(id)             ON DELETE SET NULL,
    CONSTRAINT fk_ci_reminder      FOREIGN KEY (linked_reminder_id)        REFERENCES reminders(id)         ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Indexes for common query patterns
CREATE INDEX idx_ci_workspace           ON conversation_insights(workspace_id);
CREATE INDEX idx_ci_type                ON conversation_insights(insight_type);
CREATE INDEX idx_ci_source_channel_msg  ON conversation_insights(source_channel_message_id);
CREATE INDEX idx_ci_source_dm           ON conversation_insights(source_dm_id);
CREATE INDEX idx_ci_review_status       ON conversation_insights(review_status);
CREATE INDEX idx_ci_fingerprint         ON conversation_insights(content_fingerprint);
CREATE INDEX idx_ci_created_at          ON conversation_insights(created_at);

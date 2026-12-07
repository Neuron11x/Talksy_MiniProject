-- V9: Profile Avatar & Bio, Chat/DM Attachments, and Meeting Summaries

-- 1. User profile additions
ALTER TABLE users
    ADD COLUMN avatar_url VARCHAR(500) NULL AFTER avatar_color,
    ADD COLUMN bio VARCHAR(255) NULL AFTER display_name;

-- 2. Channel message attachments
ALTER TABLE channel_messages
    ADD COLUMN attachment_url VARCHAR(500) NULL AFTER content,
    ADD COLUMN attachment_name VARCHAR(255) NULL AFTER attachment_url,
    ADD COLUMN attachment_type VARCHAR(100) NULL AFTER attachment_name,
    ADD COLUMN attachment_size BIGINT NULL AFTER attachment_type;

-- 3. Direct message attachments
ALTER TABLE direct_messages
    ADD COLUMN attachment_url VARCHAR(500) NULL AFTER content,
    ADD COLUMN attachment_name VARCHAR(255) NULL AFTER attachment_url,
    ADD COLUMN attachment_type VARCHAR(100) NULL AFTER attachment_name,
    ADD COLUMN attachment_size BIGINT NULL AFTER attachment_type;

-- 4. Persistent meeting summaries
CREATE TABLE IF NOT EXISTS meeting_summaries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    meeting_id BIGINT NOT NULL,
    workspace_id BIGINT NOT NULL,
    overall_summary TEXT,
    key_points_json JSON,
    decisions_json JSON,
    conclusions_json JSON,
    ai_model VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_ms_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id) ON DELETE CASCADE,
    CONSTRAINT fk_ms_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces (id) ON DELETE CASCADE,
    UNIQUE KEY uk_meeting_summary (meeting_id)
);


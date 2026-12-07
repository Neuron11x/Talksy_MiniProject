-- =============================================================================
-- Talksy Migration V12
-- Description: Smart Action Extraction (Action Suggestions, Per-User Dismissals,
--              Persistent Notifications, and Provenance Links)
-- =============================================================================

-- 1. Action Suggestions table
CREATE TABLE action_suggestions (
    id                           BIGINT AUTO_INCREMENT PRIMARY KEY,
    workspace_id                 BIGINT       NOT NULL,
    source_type                  VARCHAR(32)  NOT NULL,
    channel_id                   BIGINT       NULL,
    direct_conversation_id       BIGINT       NULL,
    primary_channel_message_id   BIGINT       NULL,
    primary_dm_message_id        BIGINT       NULL,
    source_message_ids_json      TEXT         NULL,
    source_excerpt               TEXT         NULL,
    source_author_id             BIGINT       NULL,
    action_type                  VARCHAR(20)  NOT NULL,
    lifecycle_status             VARCHAR(24)  NOT NULL DEFAULT 'PENDING',
    title                        VARCHAR(500) NOT NULL,
    description                  TEXT         NULL,
    priority                     VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM',
    suggested_assignee_id        BIGINT       NULL,
    suggested_assignee_name      VARCHAR(150) NULL,
    due_date                     DATE         NULL,
    due_time                     VARCHAR(20)  NULL,
    proposed_start_time          DATETIME     NULL,
    proposed_end_time            DATETIME     NULL,
    timezone                     VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    participant_ids_json         TEXT         NULL,
    missing_fields_json          TEXT         NULL,
    clarification_prompt         VARCHAR(500) NULL,
    confidence_score             DECIMAL(4,3) NOT NULL DEFAULT 0.000,
    confidence_label             VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM',
    reasoning                    VARCHAR(500) NULL,
    dedup_fingerprint            VARCHAR(64)  NOT NULL,
    source_insight_id            BIGINT       NULL,
    created_task_id              BIGINT       NULL,
    created_meeting_id           BIGINT       NULL,
    reviewed_by_id               BIGINT       NULL,
    reviewed_at                  TIMESTAMP    NULL,
    version                      BIGINT       NOT NULL DEFAULT 0,
    created_at                   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_as_workspace       FOREIGN KEY (workspace_id)               REFERENCES workspaces(id)                ON DELETE CASCADE,
    CONSTRAINT fk_as_channel         FOREIGN KEY (channel_id)                 REFERENCES channels(id)                  ON DELETE CASCADE,
    CONSTRAINT fk_as_dm_conv         FOREIGN KEY (direct_conversation_id)     REFERENCES direct_conversations(id)      ON DELETE CASCADE,
    CONSTRAINT fk_as_channel_msg     FOREIGN KEY (primary_channel_message_id) REFERENCES channel_messages(id)          ON DELETE SET NULL,
    CONSTRAINT fk_as_dm_msg          FOREIGN KEY (primary_dm_message_id)      REFERENCES direct_messages(id)           ON DELETE SET NULL,
    CONSTRAINT fk_as_source_author   FOREIGN KEY (source_author_id)           REFERENCES users(id)                     ON DELETE SET NULL,
    CONSTRAINT fk_as_assignee        FOREIGN KEY (suggested_assignee_id)      REFERENCES users(id)                     ON DELETE SET NULL,
    CONSTRAINT fk_as_insight         FOREIGN KEY (source_insight_id)          REFERENCES conversation_insights(id)     ON DELETE SET NULL,
    CONSTRAINT fk_as_created_task    FOREIGN KEY (created_task_id)            REFERENCES tasks(id)                     ON DELETE SET NULL,
    CONSTRAINT fk_as_created_meeting FOREIGN KEY (created_meeting_id)         REFERENCES meetings(id)                  ON DELETE SET NULL,
    CONSTRAINT fk_as_reviewed_by     FOREIGN KEY (reviewed_by_id)             REFERENCES users(id)                     ON DELETE SET NULL,
    CONSTRAINT uq_as_workspace_fingerprint UNIQUE (workspace_id, dedup_fingerprint),
    CONSTRAINT chk_as_source_type    CHECK (source_type IN ('CHANNEL_MESSAGE','DIRECT_MESSAGE')),
    CONSTRAINT chk_as_action_type    CHECK (action_type IN ('TASK','MEETING','REMINDER')),
    CONSTRAINT chk_as_status         CHECK (lifecycle_status IN ('PENDING','NEEDS_DETAILS','ACCEPTED','REJECTED','EXPIRED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_as_workspace_status   ON action_suggestions(workspace_id, lifecycle_status);
CREATE INDEX idx_as_channel_status     ON action_suggestions(channel_id, lifecycle_status);
CREATE INDEX idx_as_dm_status          ON action_suggestions(direct_conversation_id, lifecycle_status);
CREATE INDEX idx_as_primary_ch_msg     ON action_suggestions(primary_channel_message_id);
CREATE INDEX idx_as_primary_dm_msg     ON action_suggestions(primary_dm_message_id);

-- 2. Per-user dismissals so a personal Reject does not hide suggestions from teammates
CREATE TABLE action_suggestion_dismissals (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    suggestion_id BIGINT    NOT NULL,
    user_id       BIGINT    NOT NULL,
    dismissed_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_asd_suggestion FOREIGN KEY (suggestion_id) REFERENCES action_suggestions(id) ON DELETE CASCADE,
    CONSTRAINT fk_asd_user       FOREIGN KEY (user_id)       REFERENCES users(id)              ON DELETE CASCADE,
    CONSTRAINT uq_asd_suggestion_user UNIQUE (suggestion_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_asd_user ON action_suggestion_dismissals(user_id);

-- 3. Persistent user notifications
CREATE TABLE notifications (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id               BIGINT       NOT NULL,
    workspace_id          BIGINT       NULL,
    type                  VARCHAR(40)  NOT NULL,
    title                 VARCHAR(255) NOT NULL,
    body                  TEXT         NOT NULL,
    is_read               BOOLEAN      NOT NULL DEFAULT FALSE,
    link_path             VARCHAR(500) NULL,
    related_task_id       BIGINT       NULL,
    related_meeting_id    BIGINT       NULL,
    related_suggestion_id BIGINT       NULL,
    actor_id              BIGINT       NULL,
    created_at            TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_notif_user       FOREIGN KEY (user_id)               REFERENCES users(id)              ON DELETE CASCADE,
    CONSTRAINT fk_notif_workspace  FOREIGN KEY (workspace_id)          REFERENCES workspaces(id)         ON DELETE CASCADE,
    CONSTRAINT fk_notif_task       FOREIGN KEY (related_task_id)       REFERENCES tasks(id)              ON DELETE SET NULL,
    CONSTRAINT fk_notif_meeting    FOREIGN KEY (related_meeting_id)    REFERENCES meetings(id)           ON DELETE SET NULL,
    CONSTRAINT fk_notif_suggestion FOREIGN KEY (related_suggestion_id) REFERENCES action_suggestions(id) ON DELETE SET NULL,
    CONSTRAINT fk_notif_actor      FOREIGN KEY (actor_id)              REFERENCES users(id)              ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_notif_user_read_created ON notifications(user_id, is_read, created_at);
CREATE INDEX idx_notif_user_created      ON notifications(user_id, created_at);

-- 4. Provenance links on tasks and meetings
ALTER TABLE tasks
    ADD COLUMN source_message_ids_json TEXT NULL;

ALTER TABLE meetings
    ADD COLUMN source_channel_id         BIGINT NULL,
    ADD COLUMN source_dm_conversation_id BIGINT NULL,
    ADD COLUMN source_message_ids_json   TEXT   NULL,
    ADD CONSTRAINT fk_meetings_source_channel FOREIGN KEY (source_channel_id)         REFERENCES channels(id)             ON DELETE SET NULL,
    ADD CONSTRAINT fk_meetings_source_dm_conv FOREIGN KEY (source_dm_conversation_id) REFERENCES direct_conversations(id) ON DELETE SET NULL;


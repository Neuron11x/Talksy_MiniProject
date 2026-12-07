-- =============================================================================
-- Talksy Migration V5
-- Description: Phase 5C Step 1 — Meetings & Transcript Foundation
-- =============================================================================

-- 1. Meetings table
CREATE TABLE meetings (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    workspace_id         BIGINT NOT NULL,
    title                VARCHAR(255) NOT NULL,
    description          TEXT NULL,
    created_by_id        BIGINT NOT NULL,
    scheduled_start_time DATETIME NOT NULL,
    scheduled_end_time   DATETIME NOT NULL,
    timezone             VARCHAR(64) NOT NULL DEFAULT 'UTC',
    status               VARCHAR(32) NOT NULL DEFAULT 'SCHEDULED',
    meeting_url          VARCHAR(500) NULL,
    created_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_meetings_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE,
    CONSTRAINT fk_meetings_creator   FOREIGN KEY (created_by_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT chk_meetings_status   CHECK (status IN ('SCHEDULED','IN_PROGRESS','COMPLETED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_meetings_workspace  ON meetings(workspace_id);
CREATE INDEX idx_meetings_status     ON meetings(status);
CREATE INDEX idx_meetings_start_time ON meetings(scheduled_start_time);
CREATE INDEX idx_meetings_creator    ON meetings(created_by_id);

-- 2. Meeting participants table
CREATE TABLE meeting_participants (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    meeting_id BIGINT NOT NULL,
    user_id    BIGINT NOT NULL,
    role       VARCHAR(32) NOT NULL DEFAULT 'ATTENDEE',
    status     VARCHAR(32) NOT NULL DEFAULT 'INVITED',
    joined_at  DATETIME NULL,
    left_at    DATETIME NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_mp_meeting FOREIGN KEY (meeting_id) REFERENCES meetings(id) ON DELETE CASCADE,
    CONSTRAINT fk_mp_user    FOREIGN KEY (user_id)    REFERENCES users(id)    ON DELETE CASCADE,
    CONSTRAINT uq_meeting_user UNIQUE (meeting_id, user_id),
    CONSTRAINT chk_mp_role   CHECK (role IN ('HOST','ATTENDEE','ORGANIZER','PRESENTER')),
    CONSTRAINT chk_mp_status CHECK (status IN ('INVITED','ACCEPTED','DECLINED','ATTENDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_mp_meeting ON meeting_participants(meeting_id);
CREATE INDEX idx_mp_user    ON meeting_participants(user_id);

-- 3. Transcripts table
CREATE TABLE transcripts (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    meeting_id        BIGINT NOT NULL,
    source_type       VARCHAR(32) NOT NULL,
    original_text     LONGTEXT NOT NULL,
    source_filename   VARCHAR(255) NULL,
    language          VARCHAR(16) NOT NULL DEFAULT 'en',
    processing_status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED',
    error_message     TEXT NULL,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_transcripts_meeting     FOREIGN KEY (meeting_id) REFERENCES meetings(id) ON DELETE CASCADE,
    CONSTRAINT chk_transcripts_source_type CHECK (source_type IN ('PASTED_TEXT','TXT','VTT','SRT')),
    CONSTRAINT chk_transcripts_status      CHECK (processing_status IN ('UPLOADED','PROCESSING','PROCESSED','FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_transcripts_meeting ON transcripts(meeting_id);
CREATE INDEX idx_transcripts_status  ON transcripts(processing_status);

-- 4. Transcript segments table
CREATE TABLE transcript_segments (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    transcript_id  BIGINT NOT NULL,
    sequence_order INT NOT NULL,
    speaker_label  VARCHAR(100) NULL,
    start_time     VARCHAR(32) NULL,
    end_time       VARCHAR(32) NULL,
    content        TEXT NOT NULL,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_ts_transcript FOREIGN KEY (transcript_id) REFERENCES transcripts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_ts_transcript ON transcript_segments(transcript_id);
CREATE INDEX idx_ts_seq        ON transcript_segments(transcript_id, sequence_order);

-- 5. Extend conversation_insights for meeting transcript support
ALTER TABLE conversation_insights DROP CHECK conversation_insights_chk_2;
ALTER TABLE conversation_insights MODIFY COLUMN source_type VARCHAR(32) NOT NULL;
ALTER TABLE conversation_insights ADD CONSTRAINT chk_ci_source_type CHECK (source_type IN ('CHANNEL_MESSAGE','DIRECT_MESSAGE','MEETING_TRANSCRIPT'));

ALTER TABLE conversation_insights
    ADD COLUMN source_meeting_id BIGINT NULL,
    ADD COLUMN source_transcript_segment_id BIGINT NULL,
    ADD CONSTRAINT fk_ci_meeting FOREIGN KEY (source_meeting_id) REFERENCES meetings(id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_ci_transcript_segment FOREIGN KEY (source_transcript_segment_id) REFERENCES transcript_segments(id) ON DELETE SET NULL;

CREATE INDEX idx_ci_source_meeting ON conversation_insights(source_meeting_id);
CREATE INDEX idx_ci_source_segment ON conversation_insights(source_transcript_segment_id);

-- 6. Extend tasks for meeting provenance
ALTER TABLE tasks
    ADD COLUMN source_meeting_id BIGINT NULL,
    ADD CONSTRAINT fk_tasks_source_meeting FOREIGN KEY (source_meeting_id) REFERENCES meetings(id) ON DELETE SET NULL;

CREATE INDEX idx_tasks_source_meeting ON tasks(source_meeting_id);


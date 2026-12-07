-- =============================================================================
-- Talksy Migration V6
-- Description: Phase 5C Step 2 — Local Audio & Video Transcription Engine
-- =============================================================================

-- 1. Meeting media table
CREATE TABLE meeting_media (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    workspace_id       BIGINT NOT NULL,
    meeting_id         BIGINT NOT NULL,
    uploaded_by_id     BIGINT NOT NULL,
    original_filename  VARCHAR(255) NOT NULL,
    media_type         VARCHAR(32) NOT NULL,
    content_type       VARCHAR(100) NOT NULL,
    file_size          BIGINT NOT NULL,
    checksum_sha256    VARCHAR(64) NOT NULL,
    storage_path       VARCHAR(500) NOT NULL,
    duration_seconds   DOUBLE NULL,
    created_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_mm_workspace   FOREIGN KEY (workspace_id)   REFERENCES workspaces(id) ON DELETE CASCADE,
    CONSTRAINT fk_mm_meeting     FOREIGN KEY (meeting_id)     REFERENCES meetings(id)   ON DELETE CASCADE,
    CONSTRAINT fk_mm_uploaded_by FOREIGN KEY (uploaded_by_id) REFERENCES users(id)      ON DELETE CASCADE,
    CONSTRAINT chk_mm_media_type CHECK (media_type IN ('AUDIO', 'VIDEO'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_mm_workspace   ON meeting_media(workspace_id);
CREATE INDEX idx_mm_meeting     ON meeting_media(meeting_id);
CREATE INDEX idx_mm_uploaded_by ON meeting_media(uploaded_by_id);
CREATE INDEX idx_mm_checksum    ON meeting_media(checksum_sha256);

-- 2. Transcription jobs table
CREATE TABLE transcription_jobs (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    media_id             BIGINT NOT NULL,
    status               VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    attempt_count        INT NOT NULL DEFAULT 1,
    model_name           VARCHAR(64) NOT NULL DEFAULT 'small',
    processing_device    VARCHAR(32) NULL,
    compute_type         VARCHAR(32) NULL,
    detected_language    VARCHAR(16) NULL,
    language_probability DOUBLE NULL,
    error_code           VARCHAR(64) NULL,
    error_message        TEXT NULL,
    created_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at           DATETIME NULL,
    completed_at         DATETIME NULL,

    CONSTRAINT fk_tj_media   FOREIGN KEY (media_id) REFERENCES meeting_media(id) ON DELETE CASCADE,
    CONSTRAINT chk_tj_status CHECK (status IN ('QUEUED', 'VALIDATING', 'EXTRACTING_AUDIO', 'TRANSCRIBING', 'PERSISTING_TRANSCRIPT', 'ANALYZING', 'COMPLETED', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_tj_media  ON transcription_jobs(media_id);
CREATE INDEX idx_tj_status ON transcription_jobs(status);

-- 3. Extend transcripts table to link source media and support audio/video transcription
ALTER TABLE transcripts DROP CHECK chk_transcripts_source_type;
ALTER TABLE transcripts ADD CONSTRAINT chk_transcripts_source_type CHECK (source_type IN ('PASTED_TEXT', 'TXT', 'VTT', 'SRT', 'AUDIO_TRANSCRIPTION', 'VIDEO_TRANSCRIPTION'));

ALTER TABLE transcripts
    ADD COLUMN source_media_id BIGINT NULL,
    ADD CONSTRAINT fk_transcripts_source_media FOREIGN KEY (source_media_id) REFERENCES meeting_media(id) ON DELETE SET NULL;

CREATE INDEX idx_transcripts_source_media ON transcripts(source_media_id);


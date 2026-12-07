-- =============================================================================
-- Talksy Migration V7
-- Description: Phase 5C Step 3 — Speaker Diarization & Speaker Mappings
-- =============================================================================

-- 1. Extend transcripts table with diarization status and speaker count
ALTER TABLE transcripts
    ADD COLUMN diarization_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUESTED',
    ADD COLUMN speaker_count INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_transcripts_diarization_status CHECK (diarization_status IN ('NOT_REQUESTED', 'QUEUED', 'PROCESSING', 'COMPLETED', 'FAILED'));

CREATE INDEX idx_transcripts_diarization_status ON transcripts(diarization_status);

-- 2. Extend transcript_segments table with speaker metadata
ALTER TABLE transcript_segments
    ADD COLUMN speaker_label_source VARCHAR(32) NULL,
    ADD COLUMN speaker_confidence DOUBLE NULL,
    ADD CONSTRAINT chk_ts_speaker_label_source CHECK (speaker_label_source IS NULL OR speaker_label_source IN ('DIARIZATION', 'SOURCE_TEXT', 'MANUAL'));

-- 3. Extend transcription_jobs table with diarization progress/results
ALTER TABLE transcription_jobs
    ADD COLUMN diarization_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUESTED',
    ADD COLUMN diarization_device VARCHAR(32) NULL,
    ADD COLUMN diarization_error_message TEXT NULL,
    ADD COLUMN speaker_count INT NOT NULL DEFAULT 0;

-- 4. Create transcript_speaker_mappings table
CREATE TABLE transcript_speaker_mappings (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    transcript_id        BIGINT NOT NULL,
    speaker_label        VARCHAR(100) NOT NULL,
    participant_id       BIGINT NULL,
    custom_display_label VARCHAR(100) NULL,
    assigned_by_id       BIGINT NOT NULL,
    created_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_tsm_transcript   FOREIGN KEY (transcript_id)  REFERENCES transcripts(id)          ON DELETE CASCADE,
    CONSTRAINT fk_tsm_participant  FOREIGN KEY (participant_id) REFERENCES meeting_participants(id) ON DELETE SET NULL,
    CONSTRAINT fk_tsm_assigned_by  FOREIGN KEY (assigned_by_id) REFERENCES users(id)               ON DELETE CASCADE,
    CONSTRAINT uq_transcript_speaker UNIQUE (transcript_id, speaker_label)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_tsm_transcript  ON transcript_speaker_mappings(transcript_id);
CREATE INDEX idx_tsm_participant ON transcript_speaker_mappings(participant_id);
CREATE INDEX idx_tsm_assigned_by ON transcript_speaker_mappings(assigned_by_id);


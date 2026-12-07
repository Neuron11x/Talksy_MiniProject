-- =============================================================================
-- Talksy Migration V8
-- Description: Phase 5C Step 3.1 — Add SKIPPED diarization status
--              Updates CHECK constraints to allow SKIPPED (e.g. BLOCKED_NO_TOKEN)
--              in both transcripts and transcription_jobs tables.
-- =============================================================================

-- MySQL 8.0 does not enforce named CHECK constraints updated via ALTER.
-- Drop the old constraint and re-add with SKIPPED included.

ALTER TABLE transcripts
    DROP CONSTRAINT chk_transcripts_diarization_status;

ALTER TABLE transcripts
    ADD CONSTRAINT chk_transcripts_diarization_status
        CHECK (diarization_status IN ('NOT_REQUESTED', 'QUEUED', 'PROCESSING', 'COMPLETED', 'FAILED', 'SKIPPED'));


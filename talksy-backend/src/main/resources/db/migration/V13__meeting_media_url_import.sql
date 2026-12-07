-- Extend transcription_jobs statuses and meeting_media metadata for remote URL import

ALTER TABLE transcription_jobs
    DROP CHECK chk_tj_status,
    ADD CONSTRAINT chk_tj_status CHECK (
        status IN (
            'QUEUED',
            'VALIDATING',
            'FETCHING_MEDIA',
            'EXTRACTING_AUDIO',
            'TRANSCRIBING',
            'PERSISTING_TRANSCRIPT',
            'ANALYZING',
            'COMPLETED',
            'FAILED'
        )
    );

ALTER TABLE meeting_media
    ADD COLUMN source_origin VARCHAR(30) NOT NULL DEFAULT 'UPLOAD' AFTER media_type,
    ADD COLUMN source_url VARCHAR(2048) NULL AFTER source_origin,
    ADD COLUMN source_url_sha256 VARCHAR(64) NULL AFTER source_url,
    ADD COLUMN source_provider VARCHAR(40) NULL AFTER source_url_sha256,
    ADD COLUMN source_metadata_json TEXT NULL AFTER source_provider,
    ADD INDEX idx_mm_meeting_url_hash (meeting_id, source_url_sha256),
    ADD CONSTRAINT chk_mm_source_origin CHECK (source_origin IN ('UPLOAD', 'URL_IMPORT'));


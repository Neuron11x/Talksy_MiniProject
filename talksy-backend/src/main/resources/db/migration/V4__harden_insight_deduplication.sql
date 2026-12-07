-- V4: Harden conversation_insights deduplication
-- ============================================================
-- Phase 5A Step 2 — Revised after partial apply
-- ============================================================

-- -----------------------------------------------------------------
-- 1. Back-fill any NULL content_fingerprint values with a stable
--    surrogate so the unique constraint can be applied.
--    This is safe because V4 already ran this UPDATE successfully.
--    Re-running is idempotent: rows already have fingerprints.
-- -----------------------------------------------------------------
UPDATE conversation_insights
SET content_fingerprint = SHA2(CONCAT(id, '|MANUAL_BACKFILL'), 256)
WHERE content_fingerprint IS NULL;

-- -----------------------------------------------------------------
-- 2. Add the unique constraint on (workspace_id, content_fingerprint)
--    if it does not already exist.
--    Already applied in the partial V4 run — guard with IF NOT EXISTS
--    equivalent using a conditional approach.
-- -----------------------------------------------------------------
-- Note: the partial V4 already applied: content_fingerprint NOT NULL
-- and UNIQUE KEY uq_insight_workspace_fingerprint.
-- We skip re-applying those to avoid duplicate-key errors.

-- -----------------------------------------------------------------
-- 3. Add idx_insight_workspace_type index (was missing in partial run).
--    MySQL 8 does not support CREATE INDEX IF NOT EXISTS syntax —
--    use a stored procedure trick to check first.
-- -----------------------------------------------------------------
SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'conversation_insights'
      AND index_name = 'idx_insight_workspace_type'
);

SET @sql = IF(@idx_exists = 0,
    'CREATE INDEX idx_insight_workspace_type ON conversation_insights (workspace_id, insight_type)',
    'SELECT 1 -- index already exists'
);

PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -----------------------------------------------------------------
-- 4. Add summary_source_count column (was missing in partial run).
--    Guard with a conditional to avoid errors on re-run.
-- -----------------------------------------------------------------
SET @col_exists = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'conversation_insights'
      AND column_name = 'summary_source_count'
);

SET @sql2 = IF(@col_exists = 0,
    'ALTER TABLE conversation_insights ADD COLUMN summary_source_count INT NULL COMMENT ''Number of messages analyzed to produce a SUMMARY insight''',
    'SELECT 1 -- column already exists'
);

PREPARE stmt2 FROM @sql2;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;

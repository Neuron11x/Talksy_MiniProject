-- =============================================================================
-- Talksy Migration V2
-- Description: Refresh token table for secure JWT refresh-token rotation
-- =============================================================================

CREATE TABLE refresh_tokens (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT NOT NULL,
    -- SHA-256 hex hash of the raw opaque token (token itself is only sent via HttpOnly cookie)
    token_hash      VARCHAR(64) NOT NULL,
    -- Opaque family ID groups tokens that share a rotation lineage for replay detection
    family_id       VARCHAR(36) NOT NULL,
    expires_at      DATETIME NOT NULL,
    revoked         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_rt_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_rt_user     ON refresh_tokens(user_id);
CREATE INDEX idx_rt_hash     ON refresh_tokens(token_hash);
CREATE INDEX idx_rt_family   ON refresh_tokens(family_id);
CREATE INDEX idx_rt_expires  ON refresh_tokens(expires_at);
CREATE INDEX idx_rt_revoked  ON refresh_tokens(revoked);

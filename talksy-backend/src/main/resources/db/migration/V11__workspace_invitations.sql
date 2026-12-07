-- V11: Workspace invitations table
CREATE TABLE workspace_invitations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    workspace_id BIGINT NOT NULL,
    invitation_code VARCHAR(64) NOT NULL UNIQUE,
    inviter_user_id BIGINT NOT NULL,
    invited_email VARCHAR(255) NULL,
    role VARCHAR(50) NOT NULL DEFAULT 'MEMBER',
    max_uses INT NOT NULL DEFAULT 1,
    uses_count INT NOT NULL DEFAULT 0,
    expires_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inv_workspace FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE,
    CONSTRAINT fk_inv_user FOREIGN KEY (inviter_user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_inv_code ON workspace_invitations(invitation_code);
CREATE INDEX idx_inv_workspace ON workspace_invitations(workspace_id);


package com.talksy.dto;

import java.time.Instant;

public class WorkspaceInvitationDto {
    private Long id;
    private Long workspaceId;
    private String workspaceName;
    private String workspaceSlug;
    private String invitationCode;
    private String invitedEmail;
    private String role;
    private Integer maxUses;
    private Integer usesCount;
    private Instant expiresAt;
    private Instant createdAt;
    private boolean valid;

    public WorkspaceInvitationDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getWorkspaceName() { return workspaceName; }
    public void setWorkspaceName(String workspaceName) { this.workspaceName = workspaceName; }

    public String getWorkspaceSlug() { return workspaceSlug; }
    public void setWorkspaceSlug(String workspaceSlug) { this.workspaceSlug = workspaceSlug; }

    public String getInvitationCode() { return invitationCode; }
    public void setInvitationCode(String invitationCode) { this.invitationCode = invitationCode; }

    public String getInvitedEmail() { return invitedEmail; }
    public void setInvitedEmail(String invitedEmail) { this.invitedEmail = invitedEmail; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public Integer getMaxUses() { return maxUses; }
    public void setMaxUses(Integer maxUses) { this.maxUses = maxUses; }

    public Integer getUsesCount() { return usesCount; }
    public void setUsesCount(Integer usesCount) { this.usesCount = usesCount; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public boolean isValid() { return valid; }
    public void setValid(boolean valid) { this.valid = valid; }
}


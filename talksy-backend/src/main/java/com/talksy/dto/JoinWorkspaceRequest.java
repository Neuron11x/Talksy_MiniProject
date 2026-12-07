package com.talksy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body for joining a workspace using an invitation code when authenticated. */
public class JoinWorkspaceRequest {

    @NotBlank(message = "Invitation code is required")
    @Size(max = 120, message = "Invitation code is too long")
    private String inviteCode;

    public String getInviteCode() { return inviteCode; }
    public void setInviteCode(String inviteCode) { this.inviteCode = inviteCode; }
}

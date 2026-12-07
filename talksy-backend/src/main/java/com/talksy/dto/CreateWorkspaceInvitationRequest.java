package com.talksy.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public class CreateWorkspaceInvitationRequest {

    @Size(max = 255, message = "Invited email must not exceed 255 characters")
    private String invitedEmail;

    @Size(max = 50, message = "Role must not exceed 50 characters")
    private String role = "MEMBER";

    @Min(value = 1, message = "Max uses must be at least 1")
    @Max(value = 1000, message = "Max uses cannot exceed 1000")
    private Integer maxUses = 10;

    @Min(value = 1, message = "Expires in days must be at least 1")
    @Max(value = 365, message = "Expires in days cannot exceed 365")
    private Integer expiresInDays = 7;

    public CreateWorkspaceInvitationRequest() {}

    public String getInvitedEmail() { return invitedEmail; }
    public void setInvitedEmail(String invitedEmail) { this.invitedEmail = invitedEmail; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public Integer getMaxUses() { return maxUses; }
    public void setMaxUses(Integer maxUses) { this.maxUses = maxUses; }

    public Integer getExpiresInDays() { return expiresInDays; }
    public void setExpiresInDays(Integer expiresInDays) { this.expiresInDays = expiresInDays; }
}


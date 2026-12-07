package com.talksy.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for POST /api/auth/register.
 *
 * Supports both:
 *  1. Workspace creation flow (workspaceName, workspaceSlug, fullName, email, password)
 *  2. Workspace invitation flow (inviteCode, fullName, email, password)
 */
public class RegisterRequest {

    @NotBlank(message = "Full name is required")
    @Size(max = 100, message = "Full name must not exceed 100 characters")
    private String fullName;

    @NotBlank(message = "Email is required")
    @Email(message = "A valid email address is required")
    @Size(max = 255, message = "Email must not exceed 255 characters")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 12, max = 128, message = "Password must be between 12 and 128 characters")
    private String password;

    @Size(max = 100, message = "Workspace name must not exceed 100 characters")
    private String workspaceName;

    @Size(max = 100, message = "Workspace slug must not exceed 100 characters")
    private String workspaceSlug;

    @Size(max = 64, message = "Invitation code must not exceed 64 characters")
    private String inviteCode;

    public RegisterRequest() {}

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getWorkspaceName() { return workspaceName; }
    public void setWorkspaceName(String workspaceName) { this.workspaceName = workspaceName; }

    public String getWorkspaceSlug() { return workspaceSlug; }
    public void setWorkspaceSlug(String workspaceSlug) { this.workspaceSlug = workspaceSlug; }

    public String getWorkspaceUrl() { return workspaceSlug; }
    public void setWorkspaceUrl(String workspaceUrl) {
        if (this.workspaceSlug == null || this.workspaceSlug.isBlank()) {
            this.workspaceSlug = workspaceUrl;
        }
    }

    public String getInviteCode() { return inviteCode; }
    public void setInviteCode(String inviteCode) { this.inviteCode = inviteCode; }
}

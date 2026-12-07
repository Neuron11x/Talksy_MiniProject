package com.talksy.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Safe user profile DTO — never includes password hash, raw tokens, or secrets.
 */
public class UserDto {

    private Long id;
    private String email;
    private String fullName;
    private String displayName;
    private String bio;
    private String initials;
    private String avatarColor;
    private String avatarUrl;
    private String role;
    private String status;

    /** Summary of the user's active/primary workspace, if one exists. */
    private WorkspaceSummary workspace;

    /** All workspaces the user is an authorized member of. */
    private List<WorkspaceSummary> workspaces = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }

    public String getInitials() { return initials; }
    public void setInitials(String initials) { this.initials = initials; }

    public String getAvatarColor() { return avatarColor; }
    public void setAvatarColor(String avatarColor) { this.avatarColor = avatarColor; }

    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public WorkspaceSummary getWorkspace() { return workspace; }
    public void setWorkspace(WorkspaceSummary workspace) { this.workspace = workspace; }

    public List<WorkspaceSummary> getWorkspaces() { return workspaces; }
    public void setWorkspaces(List<WorkspaceSummary> workspaces) {
        this.workspaces = workspaces != null ? workspaces : new ArrayList<>();
    }

    /** Minimal workspace information returned with the user profile. */
    public static class WorkspaceSummary {
        private Long id;
        private String name;
        private String slug;
        private String role;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }

        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
    }
}

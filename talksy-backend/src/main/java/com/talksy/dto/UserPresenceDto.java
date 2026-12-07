package com.talksy.dto;

import java.time.Instant;

public class UserPresenceDto {

    private Long userId;
    private String email;
    private String fullName;
    private String displayName;
    private String initials;
    private String avatarColor;
    private String role;
    private String status; // "ONLINE" or "OFFLINE"
    private Instant timestamp;

    public UserPresenceDto() {}

    public UserPresenceDto(Long userId, String email, String fullName, String displayName,
                           String initials, String avatarColor, String role, String status, Instant timestamp) {
        this.userId = userId;
        this.email = email;
        this.fullName = fullName;
        this.displayName = displayName;
        this.initials = initials;
        this.avatarColor = avatarColor;
        this.role = role;
        this.status = status;
        this.timestamp = timestamp;
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getInitials() { return initials; }
    public void setInitials(String initials) { this.initials = initials; }

    public String getAvatarColor() { return avatarColor; }
    public void setAvatarColor(String avatarColor) { this.avatarColor = avatarColor; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}

package com.talksy.dto;

public class UserSummaryDto {

    private Long id;
    private String email;
    private String fullName;
    private String displayName;
    private String initials;
    private String avatarColor;
    private String avatarUrl;
    private String role;

    public UserSummaryDto() {}

    public UserSummaryDto(Long id, String email, String fullName, String displayName, String initials, String avatarColor) {
        this.id = id;
        this.email = email;
        this.fullName = fullName;
        this.displayName = displayName;
        this.initials = initials;
        this.avatarColor = avatarColor;
    }

    public UserSummaryDto(Long id, String email, String fullName, String displayName, String initials, String avatarColor, String role) {
        this.id = id;
        this.email = email;
        this.fullName = fullName;
        this.displayName = displayName;
        this.initials = initials;
        this.avatarColor = avatarColor;
        this.role = role;
    }

    public UserSummaryDto(Long id, String email, String fullName, String displayName, String initials, String avatarColor, String avatarUrl, String role) {
        this.id = id;
        this.email = email;
        this.fullName = fullName;
        this.displayName = displayName;
        this.initials = initials;
        this.avatarColor = avatarColor;
        this.avatarUrl = avatarUrl;
        this.role = role;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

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

    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}

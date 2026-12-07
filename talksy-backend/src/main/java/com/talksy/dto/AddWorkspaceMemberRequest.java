package com.talksy.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class AddWorkspaceMemberRequest {

    @NotNull(message = "User ID is required")
    private Long userId;

    @Size(max = 50, message = "Role must not exceed 50 characters")
    private String role = "MEMBER";

    public AddWorkspaceMemberRequest() {}

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}


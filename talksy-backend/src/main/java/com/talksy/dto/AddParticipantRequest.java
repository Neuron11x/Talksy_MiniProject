package com.talksy.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class AddParticipantRequest {

    @NotNull(message = "User ID is required")
    private Long userId;

    @Size(max = 32, message = "Role must not exceed 32 characters")
    private String role = "ATTENDEE";

    public AddParticipantRequest() {}

    public AddParticipantRequest(Long userId, String role) {
        this.userId = userId;
        this.role = role != null ? role : "ATTENDEE";
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
}


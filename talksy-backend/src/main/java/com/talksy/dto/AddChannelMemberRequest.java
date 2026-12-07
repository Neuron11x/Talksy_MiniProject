package com.talksy.dto;

import jakarta.validation.constraints.NotNull;

public class AddChannelMemberRequest {

    @NotNull(message = "userId is required")
    private Long userId;

    public AddChannelMemberRequest() {}

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
}

package com.talksy.dto;

import java.time.Instant;

public class ChannelTypingEvent {

    private Long workspaceId;
    private Long channelId;
    private Long userId;
    private String fullName;
    private String displayName;
    private Boolean typing;
    private Instant timestamp;

    public ChannelTypingEvent() {}

    public ChannelTypingEvent(Long workspaceId, Long channelId, Long userId, String fullName,
                              String displayName, Boolean typing, Instant timestamp) {
        this.workspaceId = workspaceId;
        this.channelId = channelId;
        this.userId = userId;
        this.fullName = fullName;
        this.displayName = displayName;
        this.typing = typing;
        this.timestamp = timestamp;
    }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public Boolean getTyping() { return typing; }
    public void setTyping(Boolean typing) { this.typing = typing; }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}

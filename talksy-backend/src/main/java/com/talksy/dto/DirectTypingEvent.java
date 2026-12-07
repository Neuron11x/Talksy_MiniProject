package com.talksy.dto;

import java.time.Instant;

public class DirectTypingEvent {

    private Long conversationId;
    private Long userId;
    private String fullName;
    private String displayName;
    private Boolean typing;
    private Instant timestamp;

    public DirectTypingEvent() {}

    public DirectTypingEvent(Long conversationId, Long userId, String fullName,
                             String displayName, Boolean typing, Instant timestamp) {
        this.conversationId = conversationId;
        this.userId = userId;
        this.fullName = fullName;
        this.displayName = displayName;
        this.typing = typing;
        this.timestamp = timestamp;
    }

    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }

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

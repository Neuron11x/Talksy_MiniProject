package com.talksy.dto;

import java.time.Instant;
import java.util.List;

public class DirectConversationDto {

    private Long id;
    private Long workspaceId;
    private List<UserSummaryDto> participants;
    private DirectMessageDto lastMessage;
    private long unreadCount;
    private Instant createdAt;

    public DirectConversationDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public List<UserSummaryDto> getParticipants() { return participants; }
    public void setParticipants(List<UserSummaryDto> participants) { this.participants = participants; }

    public DirectMessageDto getLastMessage() { return lastMessage; }
    public void setLastMessage(DirectMessageDto lastMessage) { this.lastMessage = lastMessage; }

    public long getUnreadCount() { return unreadCount; }
    public void setUnreadCount(long unreadCount) { this.unreadCount = unreadCount; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

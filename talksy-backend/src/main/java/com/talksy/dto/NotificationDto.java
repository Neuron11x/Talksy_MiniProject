package com.talksy.dto;

import java.time.Instant;

public class NotificationDto {

    private Long id;
    private Long workspaceId;
    private String type;
    private String title;
    private String body;
    private Boolean isRead;
    private String linkPath;
    private Long relatedTaskId;
    private Long relatedMeetingId;
    private Long relatedSuggestionId;
    private UserSummaryDto actor;
    private Instant createdAt;

    public NotificationDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public Boolean getIsRead() { return isRead; }
    public void setIsRead(Boolean isRead) { this.isRead = isRead; }

    public String getLinkPath() { return linkPath; }
    public void setLinkPath(String linkPath) { this.linkPath = linkPath; }

    public Long getRelatedTaskId() { return relatedTaskId; }
    public void setRelatedTaskId(Long relatedTaskId) { this.relatedTaskId = relatedTaskId; }

    public Long getRelatedMeetingId() { return relatedMeetingId; }
    public void setRelatedMeetingId(Long relatedMeetingId) { this.relatedMeetingId = relatedMeetingId; }

    public Long getRelatedSuggestionId() { return relatedSuggestionId; }
    public void setRelatedSuggestionId(Long relatedSuggestionId) { this.relatedSuggestionId = relatedSuggestionId; }

    public UserSummaryDto getActor() { return actor; }
    public void setActor(UserSummaryDto actor) { this.actor = actor; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}


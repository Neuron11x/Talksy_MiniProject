package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.time.LocalDate;

public class TaskDto {

    private Long id;
    private Long workspaceId;
    private String title;
    private String description;
    private String status;
    private String priority;
    private UserSummaryDto assignee;
    private UserSummaryDto creator;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;

    private String dueTime;
    private String dueLabel;
    private String channelTag;
    private String source;
    private Long sourceMessageId;
    private Long sourceDmMessageId;
    private Long sourceMeetingId;
    private String sourceQuote;
    private String sourceChannelName;
    private String sourceAuthorName;
    private String sourceTimestamp;
    private String sourceMessageIdsJson;
    private Instant createdAt;
    private Instant updatedAt;

    public TaskDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public UserSummaryDto getAssignee() { return assignee; }
    public void setAssignee(UserSummaryDto assignee) { this.assignee = assignee; }

    public UserSummaryDto getCreator() { return creator; }
    public void setCreator(UserSummaryDto creator) { this.creator = creator; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public String getDueTime() { return dueTime; }
    public void setDueTime(String dueTime) { this.dueTime = dueTime; }

    public String getDueLabel() { return dueLabel; }
    public void setDueLabel(String dueLabel) { this.dueLabel = dueLabel; }

    public String getChannelTag() { return channelTag; }
    public void setChannelTag(String channelTag) { this.channelTag = channelTag; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Long getSourceMessageId() { return sourceMessageId; }
    public void setSourceMessageId(Long sourceMessageId) { this.sourceMessageId = sourceMessageId; }

    public Long getSourceDmMessageId() { return sourceDmMessageId; }
    public void setSourceDmMessageId(Long sourceDmMessageId) { this.sourceDmMessageId = sourceDmMessageId; }

    public Long getSourceMeetingId() { return sourceMeetingId; }
    public void setSourceMeetingId(Long sourceMeetingId) { this.sourceMeetingId = sourceMeetingId; }

    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }

    public String getSourceChannelName() { return sourceChannelName; }
    public void setSourceChannelName(String sourceChannelName) { this.sourceChannelName = sourceChannelName; }

    public String getSourceAuthorName() { return sourceAuthorName; }
    public void setSourceAuthorName(String sourceAuthorName) { this.sourceAuthorName = sourceAuthorName; }

    public String getSourceTimestamp() { return sourceTimestamp; }
    public void setSourceTimestamp(String sourceTimestamp) { this.sourceTimestamp = sourceTimestamp; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

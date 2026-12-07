package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public class CreateTaskRequest {

    @NotBlank(message = "Task title is required")
    @Size(max = 255, message = "Task title cannot exceed 255 characters")
    private String title;

    private String description;

    @Size(max = 50, message = "Status cannot exceed 50 characters")
    private String status = "PENDING";

    @Size(max = 50, message = "Priority cannot exceed 50 characters")
    private String priority = "MEDIUM";

    private Long assigneeId;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;

    @Size(max = 20, message = "Due time cannot exceed 20 characters")
    private String dueTime;

    @Size(max = 100, message = "Channel tag cannot exceed 100 characters")
    private String channelTag;

    @Size(max = 50, message = "Source cannot exceed 50 characters")
    private String source = "MANUAL";

    private Long sourceMessageId;

    private Long sourceDmMessageId;

    private String sourceMessageIdsJson;

    private String sourceQuote;

    @Size(max = 100, message = "Source channel name cannot exceed 100 characters")
    private String sourceChannelName;

    @Size(max = 100, message = "Source author name cannot exceed 100 characters")
    private String sourceAuthorName;

    @Size(max = 50, message = "Source timestamp cannot exceed 50 characters")
    private String sourceTimestamp;

    public CreateTaskRequest() {}

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public Long getAssigneeId() { return assigneeId; }
    public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public String getDueTime() { return dueTime; }
    public void setDueTime(String dueTime) { this.dueTime = dueTime; }

    public String getChannelTag() { return channelTag; }
    public void setChannelTag(String channelTag) { this.channelTag = channelTag; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Long getSourceMessageId() { return sourceMessageId; }
    public void setSourceMessageId(Long sourceMessageId) { this.sourceMessageId = sourceMessageId; }

    public Long getSourceDmMessageId() { return sourceDmMessageId; }
    public void setSourceDmMessageId(Long sourceDmMessageId) { this.sourceDmMessageId = sourceDmMessageId; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }

    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }

    public String getSourceChannelName() { return sourceChannelName; }
    public void setSourceChannelName(String sourceChannelName) { this.sourceChannelName = sourceChannelName; }

    public String getSourceAuthorName() { return sourceAuthorName; }
    public void setSourceAuthorName(String sourceAuthorName) { this.sourceAuthorName = sourceAuthorName; }

    public String getSourceTimestamp() { return sourceTimestamp; }
    public void setSourceTimestamp(String sourceTimestamp) { this.sourceTimestamp = sourceTimestamp; }
}

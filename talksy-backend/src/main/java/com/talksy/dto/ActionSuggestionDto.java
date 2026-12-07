package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class ActionSuggestionDto {

    private Long id;
    private Long workspaceId;
    private String sourceType;
    private Long channelId;
    private Long directConversationId;
    private Long primaryChannelMessageId;
    private Long primaryDmMessageId;
    private List<Long> sourceMessageIds = new ArrayList<>();
    private String sourceExcerpt;
    private UserSummaryDto sourceAuthor;

    private String actionType;
    private String lifecycleStatus;

    private String title;
    private String description;
    private String priority;

    private UserSummaryDto suggestedAssignee;
    private String suggestedAssigneeName;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;

    private String dueTime;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime proposedStartTime;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime proposedEndTime;

    private String timezone;
    private List<Long> participantIds = new ArrayList<>();
    private List<UserSummaryDto> participants = new ArrayList<>();
    private List<String> missingFields = new ArrayList<>();
    private String clarificationPrompt;

    private BigDecimal confidenceScore;
    private String confidenceLabel;
    private String reasoning;

    private Long sourceInsightId;
    private Long createdTaskId;
    private Long createdMeetingId;
    private UserSummaryDto reviewedBy;
    private Instant reviewedAt;
    private Long version;
    private Instant createdAt;
    private Instant updatedAt;

    public ActionSuggestionDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }

    public Long getChannelId() { return channelId; }
    public void setChannelId(Long channelId) { this.channelId = channelId; }

    public Long getDirectConversationId() { return directConversationId; }
    public void setDirectConversationId(Long directConversationId) { this.directConversationId = directConversationId; }

    public Long getPrimaryChannelMessageId() { return primaryChannelMessageId; }
    public void setPrimaryChannelMessageId(Long primaryChannelMessageId) { this.primaryChannelMessageId = primaryChannelMessageId; }

    public Long getPrimaryDmMessageId() { return primaryDmMessageId; }
    public void setPrimaryDmMessageId(Long primaryDmMessageId) { this.primaryDmMessageId = primaryDmMessageId; }

    public List<Long> getSourceMessageIds() { return sourceMessageIds; }
    public void setSourceMessageIds(List<Long> sourceMessageIds) { this.sourceMessageIds = sourceMessageIds; }

    public String getSourceExcerpt() { return sourceExcerpt; }
    public void setSourceExcerpt(String sourceExcerpt) { this.sourceExcerpt = sourceExcerpt; }

    public UserSummaryDto getSourceAuthor() { return sourceAuthor; }
    public void setSourceAuthor(UserSummaryDto sourceAuthor) { this.sourceAuthor = sourceAuthor; }

    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }

    public String getLifecycleStatus() { return lifecycleStatus; }
    public void setLifecycleStatus(String lifecycleStatus) { this.lifecycleStatus = lifecycleStatus; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public UserSummaryDto getSuggestedAssignee() { return suggestedAssignee; }
    public void setSuggestedAssignee(UserSummaryDto suggestedAssignee) { this.suggestedAssignee = suggestedAssignee; }

    public String getSuggestedAssigneeName() { return suggestedAssigneeName; }
    public void setSuggestedAssigneeName(String suggestedAssigneeName) { this.suggestedAssigneeName = suggestedAssigneeName; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public String getDueTime() { return dueTime; }
    public void setDueTime(String dueTime) { this.dueTime = dueTime; }

    public LocalDateTime getProposedStartTime() { return proposedStartTime; }
    public void setProposedStartTime(LocalDateTime proposedStartTime) { this.proposedStartTime = proposedStartTime; }

    public LocalDateTime getProposedEndTime() { return proposedEndTime; }
    public void setProposedEndTime(LocalDateTime proposedEndTime) { this.proposedEndTime = proposedEndTime; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public List<Long> getParticipantIds() { return participantIds; }
    public void setParticipantIds(List<Long> participantIds) { this.participantIds = participantIds; }

    public List<UserSummaryDto> getParticipants() { return participants; }
    public void setParticipants(List<UserSummaryDto> participants) { this.participants = participants; }

    public List<String> getMissingFields() { return missingFields; }
    public void setMissingFields(List<String> missingFields) { this.missingFields = missingFields; }

    public String getClarificationPrompt() { return clarificationPrompt; }
    public void setClarificationPrompt(String clarificationPrompt) { this.clarificationPrompt = clarificationPrompt; }

    public BigDecimal getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }

    public String getConfidenceLabel() { return confidenceLabel; }
    public void setConfidenceLabel(String confidenceLabel) { this.confidenceLabel = confidenceLabel; }

    public String getReasoning() { return reasoning; }
    public void setReasoning(String reasoning) { this.reasoning = reasoning; }

    public Long getSourceInsightId() { return sourceInsightId; }
    public void setSourceInsightId(Long sourceInsightId) { this.sourceInsightId = sourceInsightId; }

    public Long getCreatedTaskId() { return createdTaskId; }
    public void setCreatedTaskId(Long createdTaskId) { this.createdTaskId = createdTaskId; }

    public Long getCreatedMeetingId() { return createdMeetingId; }
    public void setCreatedMeetingId(Long createdMeetingId) { this.createdMeetingId = createdMeetingId; }

    public UserSummaryDto getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(UserSummaryDto reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


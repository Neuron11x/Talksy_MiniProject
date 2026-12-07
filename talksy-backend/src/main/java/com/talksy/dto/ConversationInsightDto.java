package com.talksy.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Safe, public-facing representation of a ConversationInsight.
 * Does not expose entity internals, JPA relationships, or authentication fields.
 */
public class ConversationInsightDto {

    private Long id;
    private Long workspaceId;
    private String insightType;       // TASK | DEADLINE | MEETING | EVENT | DECISION | SUMMARY
    private String title;
    private String detail;
    private String sourceQuote;
    private UserSummaryDto assignee;
    private LocalDate eventDate;
    private String eventTime;
    private BigDecimal confidenceScore;
    private String confidenceLabel;   // HIGH | MEDIUM | LOW
    private String sourceType;        // CHANNEL_MESSAGE | DIRECT_MESSAGE | MEETING_TRANSCRIPT
    private Long sourceChannelMessageId;
    private Long sourceDmMessageId;
    private Long sourceMeetingId;
    private Long sourceTranscriptSegmentId;
    private String speakerLabel;
    private String speakerDisplayName;
    private String reviewStatus;      // PENDING | ACCEPTED | DISMISSED
    private Long linkedTaskId;
    private Long linkedReminderId;
    private Integer summarySourceCount;
    private Instant createdAt;

    public ConversationInsightDto() {}

    // Getters/setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getInsightType() { return insightType; }
    public void setInsightType(String insightType) { this.insightType = insightType; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }

    public UserSummaryDto getAssignee() { return assignee; }
    public void setAssignee(UserSummaryDto assignee) { this.assignee = assignee; }

    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }

    public String getEventTime() { return eventTime; }
    public void setEventTime(String eventTime) { this.eventTime = eventTime; }

    public BigDecimal getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }

    public String getConfidenceLabel() { return confidenceLabel; }
    public void setConfidenceLabel(String confidenceLabel) { this.confidenceLabel = confidenceLabel; }

    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }

    public Long getSourceChannelMessageId() { return sourceChannelMessageId; }
    public void setSourceChannelMessageId(Long sourceChannelMessageId) { this.sourceChannelMessageId = sourceChannelMessageId; }

    public Long getSourceDmMessageId() { return sourceDmMessageId; }
    public void setSourceDmMessageId(Long sourceDmMessageId) { this.sourceDmMessageId = sourceDmMessageId; }

    public Long getSourceMeetingId() { return sourceMeetingId; }
    public void setSourceMeetingId(Long sourceMeetingId) { this.sourceMeetingId = sourceMeetingId; }

    public Long getSourceTranscriptSegmentId() { return sourceTranscriptSegmentId; }
    public void setSourceTranscriptSegmentId(Long sourceTranscriptSegmentId) { this.sourceTranscriptSegmentId = sourceTranscriptSegmentId; }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public String getSpeakerDisplayName() { return speakerDisplayName; }
    public void setSpeakerDisplayName(String speakerDisplayName) { this.speakerDisplayName = speakerDisplayName; }

    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }

    public Long getLinkedTaskId() { return linkedTaskId; }
    public void setLinkedTaskId(Long linkedTaskId) { this.linkedTaskId = linkedTaskId; }

    public Long getLinkedReminderId() { return linkedReminderId; }
    public void setLinkedReminderId(Long linkedReminderId) { this.linkedReminderId = linkedReminderId; }

    public Integer getSummarySourceCount() { return summarySourceCount; }
    public void setSummarySourceCount(Integer summarySourceCount) { this.summarySourceCount = summarySourceCount; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

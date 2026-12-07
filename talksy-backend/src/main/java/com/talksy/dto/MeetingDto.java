package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.time.LocalDateTime;

public class MeetingDto {

    private Long id;
    private Long workspaceId;
    private String title;
    private String description;
    private UserSummaryDto createdBy;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime scheduledStartTime;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime scheduledEndTime;

    private String timezone;
    private String status;
    private String meetingUrl;
    private int participantCount;
    private boolean hasTranscript;
    private String transcriptStatus;
    private Long sourceChannelId;
    private Long sourceDmConversationId;
    private String sourceMessageIdsJson;
    private Instant createdAt;
    private Instant updatedAt;

    public MeetingDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public UserSummaryDto getCreatedBy() { return createdBy; }
    public void setCreatedBy(UserSummaryDto createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getScheduledStartTime() { return scheduledStartTime; }
    public void setScheduledStartTime(LocalDateTime scheduledStartTime) { this.scheduledStartTime = scheduledStartTime; }

    public LocalDateTime getScheduledEndTime() { return scheduledEndTime; }
    public void setScheduledEndTime(LocalDateTime scheduledEndTime) { this.scheduledEndTime = scheduledEndTime; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String meetingUrl) { this.meetingUrl = meetingUrl; }

    public int getParticipantCount() { return participantCount; }
    public void setParticipantCount(int participantCount) { this.participantCount = participantCount; }

    public boolean isHasTranscript() { return hasTranscript; }
    public void setHasTranscript(boolean hasTranscript) { this.hasTranscript = hasTranscript; }

    public String getTranscriptStatus() { return transcriptStatus; }
    public void setTranscriptStatus(String transcriptStatus) { this.transcriptStatus = transcriptStatus; }

    public Long getSourceChannelId() { return sourceChannelId; }
    public void setSourceChannelId(Long sourceChannelId) { this.sourceChannelId = sourceChannelId; }

    public Long getSourceDmConversationId() { return sourceDmConversationId; }
    public void setSourceDmConversationId(Long sourceDmConversationId) { this.sourceDmConversationId = sourceDmConversationId; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


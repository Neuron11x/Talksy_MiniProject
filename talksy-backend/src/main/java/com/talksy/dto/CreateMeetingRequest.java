package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public class CreateMeetingRequest {

    @NotBlank(message = "Title is required")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    private String description;

    @NotNull(message = "Scheduled start time is required")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime scheduledStartTime;

    @NotNull(message = "Scheduled end time is required")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime scheduledEndTime;

    @Size(max = 64, message = "Timezone must not exceed 64 characters")
    private String timezone = "UTC";

    @Size(max = 500, message = "Meeting URL must not exceed 500 characters")
    private String meetingUrl;

    private List<Long> participantIds;

    private Long sourceChannelId;

    private Long sourceDmConversationId;

    private String sourceMessageIdsJson;

    public CreateMeetingRequest() {}

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public LocalDateTime getScheduledStartTime() { return scheduledStartTime; }
    public void setScheduledStartTime(LocalDateTime scheduledStartTime) { this.scheduledStartTime = scheduledStartTime; }

    public LocalDateTime getScheduledEndTime() { return scheduledEndTime; }
    public void setScheduledEndTime(LocalDateTime scheduledEndTime) { this.scheduledEndTime = scheduledEndTime; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String meetingUrl) { this.meetingUrl = meetingUrl; }

    public List<Long> getParticipantIds() { return participantIds; }
    public void setParticipantIds(List<Long> participantIds) { this.participantIds = participantIds; }

    public Long getSourceChannelId() { return sourceChannelId; }
    public void setSourceChannelId(Long sourceChannelId) { this.sourceChannelId = sourceChannelId; }

    public Long getSourceDmConversationId() { return sourceDmConversationId; }
    public void setSourceDmConversationId(Long sourceDmConversationId) { this.sourceDmConversationId = sourceDmConversationId; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }
}


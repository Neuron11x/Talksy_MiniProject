package com.talksy.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class UpdateActionSuggestionRequest {

    @Size(max = 500, message = "Title must not exceed 500 characters")
    private String title;

    private String description;

    @Size(max = 20, message = "Priority must not exceed 20 characters")
    private String priority;

    private Long suggestedAssigneeId;
    private Boolean clearAssignee;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;
    private Boolean clearDueDate;

    @Size(max = 20, message = "Due time must not exceed 20 characters")
    private String dueTime;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime proposedStartTime;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime proposedEndTime;

    @Size(max = 64, message = "Timezone must not exceed 64 characters")
    private String timezone;

    private List<Long> participantIds;

    public UpdateActionSuggestionRequest() {}

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public Long getSuggestedAssigneeId() { return suggestedAssigneeId; }
    public void setSuggestedAssigneeId(Long suggestedAssigneeId) { this.suggestedAssigneeId = suggestedAssigneeId; }

    public Boolean getClearAssignee() { return clearAssignee; }
    public void setClearAssignee(Boolean clearAssignee) { this.clearAssignee = clearAssignee; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public Boolean getClearDueDate() { return clearDueDate; }
    public void setClearDueDate(Boolean clearDueDate) { this.clearDueDate = clearDueDate; }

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
}


package com.talksy.dto;

import java.time.Instant;

public class SpeakerMappingDto {

    private Long id;
    private Long transcriptId;
    private String speakerLabel;
    private Long participantId;
    private String participantName;
    private String customDisplayLabel;
    private String resolvedDisplayName;
    private Long assignedById;
    private String assignedByName;
    private Instant updatedAt;

    public SpeakerMappingDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getTranscriptId() { return transcriptId; }
    public void setTranscriptId(Long transcriptId) { this.transcriptId = transcriptId; }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public Long getParticipantId() { return participantId; }
    public void setParticipantId(Long participantId) { this.participantId = participantId; }

    public String getParticipantName() { return participantName; }
    public void setParticipantName(String participantName) { this.participantName = participantName; }

    public String getCustomDisplayLabel() { return customDisplayLabel; }
    public void setCustomDisplayLabel(String customDisplayLabel) { this.customDisplayLabel = customDisplayLabel; }

    public String getResolvedDisplayName() { return resolvedDisplayName; }
    public void setResolvedDisplayName(String resolvedDisplayName) { this.resolvedDisplayName = resolvedDisplayName; }

    public Long getAssignedById() { return assignedById; }
    public void setAssignedById(Long assignedById) { this.assignedById = assignedById; }

    public String getAssignedByName() { return assignedByName; }
    public void setAssignedByName(String assignedByName) { this.assignedByName = assignedByName; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


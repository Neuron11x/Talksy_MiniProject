package com.talksy.dto;

import jakarta.validation.constraints.Size;

public class SaveSpeakerMappingRequest {

    private Long participantId;

    @Size(max = 100, message = "Custom display label cannot exceed 100 characters")
    private String customDisplayLabel;

    public SaveSpeakerMappingRequest() {}

    public SaveSpeakerMappingRequest(Long participantId, String customDisplayLabel) {
        this.participantId = participantId;
        this.customDisplayLabel = customDisplayLabel;
    }

    public Long getParticipantId() { return participantId; }
    public void setParticipantId(Long participantId) { this.participantId = participantId; }

    public String getCustomDisplayLabel() { return customDisplayLabel; }
    public void setCustomDisplayLabel(String customDisplayLabel) { this.customDisplayLabel = customDisplayLabel; }
}


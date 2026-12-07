package com.talksy.dto;

import jakarta.validation.constraints.NotNull;

public class CreateDirectConversationRequest {

    @NotNull(message = "participantId is required")
    private Long participantId;

    public CreateDirectConversationRequest() {}

    public Long getParticipantId() { return participantId; }
    public void setParticipantId(Long participantId) { this.participantId = participantId; }
}

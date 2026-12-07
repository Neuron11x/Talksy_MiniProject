package com.talksy.dto;

import jakarta.validation.constraints.NotNull;

public class TypingRequest {

    @NotNull(message = "Typing state must not be null")
    private Boolean typing;

    public TypingRequest() {}

    public TypingRequest(Boolean typing) {
        this.typing = typing;
    }

    public Boolean getTyping() { return typing; }
    public void setTyping(Boolean typing) { this.typing = typing; }
}

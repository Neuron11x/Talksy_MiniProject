package com.talksy.dto;

public class RejectActionSuggestionRequest {

    /**
     * When true, marks the suggestion globally REJECTED for the conversation/workspace.
     * Defaults to false (personal dismissal: only hides for the acting user).
     */
    private Boolean globalReject = false;

    public RejectActionSuggestionRequest() {}

    public Boolean getGlobalReject() { return globalReject; }
    public void setGlobalReject(Boolean globalReject) { this.globalReject = globalReject; }
}


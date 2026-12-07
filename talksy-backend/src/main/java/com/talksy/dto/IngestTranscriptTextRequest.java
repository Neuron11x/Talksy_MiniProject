package com.talksy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class IngestTranscriptTextRequest {

    @NotBlank(message = "Transcript text cannot be empty")
    private String text;

    @Size(max = 16, message = "Language must not exceed 16 characters")
    private String language = "en";

    public IngestTranscriptTextRequest() {}

    public IngestTranscriptTextRequest(String text) {
        this.text = text;
        this.language = "en";
    }

    public String getText() { return text; }
    public void setText(String text) { this.text = text; }

    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
}


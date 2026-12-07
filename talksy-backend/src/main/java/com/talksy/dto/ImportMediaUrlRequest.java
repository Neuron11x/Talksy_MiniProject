package com.talksy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for importing a meeting recording or caption stream from an external HTTPS URL.
 */
public class ImportMediaUrlRequest {

    @NotBlank(message = "Recording URL is required")
    @Size(max = 2048, message = "Recording URL cannot exceed 2048 characters")
    private String url;

    @Size(max = 255, message = "Title override cannot exceed 255 characters")
    private String title;

    public ImportMediaUrlRequest() {}

    public ImportMediaUrlRequest(String url) {
        this.url = url;
    }

    public ImportMediaUrlRequest(String url, String title) {
        this.url = url;
        this.title = title;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}

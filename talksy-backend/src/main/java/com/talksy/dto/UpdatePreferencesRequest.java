package com.talksy.dto;

public class UpdatePreferencesRequest {
    private String theme;
    private String messageDensity;
    private String fontSize;

    public UpdatePreferencesRequest() {}

    public UpdatePreferencesRequest(String theme, String messageDensity, String fontSize) {
        this.theme = theme;
        this.messageDensity = messageDensity;
        this.fontSize = fontSize;
    }

    public String getTheme() {
        return theme;
    }

    public void setTheme(String theme) {
        this.theme = theme;
    }

    public String getMessageDensity() {
        return messageDensity;
    }

    public void setMessageDensity(String messageDensity) {
        this.messageDensity = messageDensity;
    }

    public String getFontSize() {
        return fontSize;
    }

    public void setFontSize(String fontSize) {
        this.fontSize = fontSize;
    }
}


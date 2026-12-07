package com.talksy.dto;

public class UploadMediaResponse {

    private MediaDto media;
    private TranscriptionJobDto job;

    public UploadMediaResponse() {}

    public UploadMediaResponse(MediaDto media, TranscriptionJobDto job) {
        this.media = media;
        this.job = job;
    }

    public MediaDto getMedia() { return media; }
    public void setMedia(MediaDto media) { this.media = media; }

    public TranscriptionJobDto getJob() { return job; }
    public void setJob(TranscriptionJobDto job) { this.job = job; }
}


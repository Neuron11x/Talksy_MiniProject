package com.talksy.dto;

import java.time.Instant;

public class TranscriptionJobDto {

    private Long id;
    private Long mediaId;
    private String status;
    private Integer attemptCount;
    private String modelName;
    private String processingDevice;
    private String computeType;
    private String detectedLanguage;
    private Double languageProbability;
    private String errorCode;
    private String errorMessage;
    private String diarizationStatus;
    private String diarizationDevice;
    private String diarizationErrorMessage;
    private Integer speakerCount;
    private Instant createdAt;
    private Instant startedAt;
    private Instant completedAt;

    public TranscriptionJobDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMediaId() { return mediaId; }
    public void setMediaId(Long mediaId) { this.mediaId = mediaId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getAttemptCount() { return attemptCount; }
    public void setAttemptCount(Integer attemptCount) { this.attemptCount = attemptCount; }

    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }

    public String getProcessingDevice() { return processingDevice; }
    public void setProcessingDevice(String processingDevice) { this.processingDevice = processingDevice; }

    public String getComputeType() { return computeType; }
    public void setComputeType(String computeType) { this.computeType = computeType; }

    public String getDetectedLanguage() { return detectedLanguage; }
    public void setDetectedLanguage(String detectedLanguage) { this.detectedLanguage = detectedLanguage; }

    public Double getLanguageProbability() { return languageProbability; }
    public void setLanguageProbability(Double languageProbability) { this.languageProbability = languageProbability; }

    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getDiarizationStatus() { return diarizationStatus; }
    public void setDiarizationStatus(String diarizationStatus) { this.diarizationStatus = diarizationStatus; }

    public String getDiarizationDevice() { return diarizationDevice; }
    public void setDiarizationDevice(String diarizationDevice) { this.diarizationDevice = diarizationDevice; }

    public String getDiarizationErrorMessage() { return diarizationErrorMessage; }
    public void setDiarizationErrorMessage(String diarizationErrorMessage) { this.diarizationErrorMessage = diarizationErrorMessage; }

    public Integer getSpeakerCount() { return speakerCount; }
    public void setSpeakerCount(Integer speakerCount) { this.speakerCount = speakerCount; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}

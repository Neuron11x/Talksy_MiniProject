package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "transcription_jobs")
public class TranscriptionJob {

    public enum Status {
        QUEUED,
        VALIDATING,
        FETCHING_MEDIA,
        EXTRACTING_AUDIO,
        TRANSCRIBING,
        PERSISTING_TRANSCRIPT,
        ANALYZING,
        COMPLETED,
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "media_id", nullable = false)
    private MeetingMedia media;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Status status = Status.QUEUED;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount = 1;

    @Column(name = "model_name", nullable = false, length = 64)
    private String modelName = "small";

    @Column(name = "processing_device", length = 32)
    private String processingDevice;

    @Column(name = "compute_type", length = 32)
    private String computeType;

    @Column(name = "detected_language", length = 16)
    private String detectedLanguage;

    @Column(name = "language_probability")
    private Double languageProbability;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "diarization_status", nullable = false, length = 32)
    private String diarizationStatus = "NOT_REQUESTED";

    @Column(name = "diarization_device", length = 32)
    private String diarizationDevice;

    @Column(name = "diarization_error_message", columnDefinition = "TEXT")
    private String diarizationErrorMessage;

    @Column(name = "speaker_count", nullable = false)
    private Integer speakerCount = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    public TranscriptionJob() {}

    public TranscriptionJob(MeetingMedia media) {
        this.media = media;
        this.status = Status.QUEUED;
        this.attemptCount = 1;
        this.modelName = "small";
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public MeetingMedia getMedia() { return media; }
    public void setMedia(MeetingMedia media) { this.media = media; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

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


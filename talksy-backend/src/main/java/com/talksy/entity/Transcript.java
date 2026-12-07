package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "transcripts")
public class Transcript {

    public enum SourceType {
        PASTED_TEXT,
        TXT,
        VTT,
        SRT,
        AUDIO_TRANSCRIPTION,
        VIDEO_TRANSCRIPTION
    }

    public enum ProcessingStatus {
        UPLOADED,
        PROCESSING,
        PROCESSED,
        FAILED
    }

    public enum DiarizationStatus {
        NOT_REQUESTED,
        QUEUED,
        PROCESSING,
        COMPLETED,
        FAILED,
        SKIPPED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meeting_id", nullable = false)
    private Meeting meeting;

    @Column(name = "source_type", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private SourceType sourceType;

    @Column(name = "original_text", nullable = false, columnDefinition = "LONGTEXT")
    private String originalText;

    @Column(name = "source_filename", length = 255)
    private String sourceFilename;

    @Column(nullable = false, length = 16)
    private String language = "en";

    @Column(name = "processing_status", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private ProcessingStatus processingStatus = ProcessingStatus.UPLOADED;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "diarization_status", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private DiarizationStatus diarizationStatus = DiarizationStatus.NOT_REQUESTED;

    @Column(name = "speaker_count", nullable = false)
    private Integer speakerCount = 0;

    @OneToMany(mappedBy = "transcript", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sequenceOrder ASC")
    private List<TranscriptSegment> segments = new ArrayList<>();

    @OneToMany(mappedBy = "transcript", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<TranscriptSpeakerMapping> speakerMappings = new ArrayList<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_media_id")
    private MeetingMedia sourceMedia;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Transcript() {}

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (updatedAt == null) updatedAt = Instant.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    // Getters and Setters

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Meeting getMeeting() { return meeting; }
    public void setMeeting(Meeting meeting) { this.meeting = meeting; }

    public SourceType getSourceType() { return sourceType; }
    public void setSourceType(SourceType sourceType) { this.sourceType = sourceType; }

    public String getOriginalText() { return originalText; }
    public void setOriginalText(String originalText) { this.originalText = originalText; }

    public String getSourceFilename() { return sourceFilename; }
    public void setSourceFilename(String sourceFilename) { this.sourceFilename = sourceFilename; }

    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }

    public ProcessingStatus getProcessingStatus() { return processingStatus; }
    public void setProcessingStatus(ProcessingStatus processingStatus) { this.processingStatus = processingStatus; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public List<TranscriptSegment> getSegments() { return segments; }
    public void setSegments(List<TranscriptSegment> segments) { this.segments = segments; }

    public MeetingMedia getSourceMedia() { return sourceMedia; }
    public void setSourceMedia(MeetingMedia sourceMedia) { this.sourceMedia = sourceMedia; }

    public DiarizationStatus getDiarizationStatus() { return diarizationStatus; }
    public void setDiarizationStatus(DiarizationStatus diarizationStatus) { this.diarizationStatus = diarizationStatus; }

    public Integer getSpeakerCount() { return speakerCount; }
    public void setSpeakerCount(Integer speakerCount) { this.speakerCount = speakerCount; }

    public List<TranscriptSpeakerMapping> getSpeakerMappings() { return speakerMappings; }
    public void setSpeakerMappings(List<TranscriptSpeakerMapping> speakerMappings) { this.speakerMappings = speakerMappings; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


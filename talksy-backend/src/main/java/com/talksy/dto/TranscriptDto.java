package com.talksy.dto;

import java.time.Instant;
import java.util.List;

public class TranscriptDto {

    private Long id;
    private Long meetingId;
    private Long sourceMediaId;
    private String sourceType;
    private String sourceFilename;
    private String language;
    private String processingStatus;
    private String errorMessage;
    private String diarizationStatus;
    private int speakerCount;
    private int segmentCount;
    private List<TranscriptSegmentDto> segments;
    private Instant createdAt;
    private Instant updatedAt;

    public TranscriptDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getMeetingId() { return meetingId; }
    public void setMeetingId(Long meetingId) { this.meetingId = meetingId; }

    public Long getSourceMediaId() { return sourceMediaId; }
    public void setSourceMediaId(Long sourceMediaId) { this.sourceMediaId = sourceMediaId; }

    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }

    public String getSourceFilename() { return sourceFilename; }
    public void setSourceFilename(String sourceFilename) { this.sourceFilename = sourceFilename; }

    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }

    public String getProcessingStatus() { return processingStatus; }
    public void setProcessingStatus(String processingStatus) { this.processingStatus = processingStatus; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public String getDiarizationStatus() { return diarizationStatus; }
    public void setDiarizationStatus(String diarizationStatus) { this.diarizationStatus = diarizationStatus; }

    public int getSpeakerCount() { return speakerCount; }
    public void setSpeakerCount(int speakerCount) { this.speakerCount = speakerCount; }

    public int getSegmentCount() { return segmentCount; }
    public void setSegmentCount(int segmentCount) { this.segmentCount = segmentCount; }

    public List<TranscriptSegmentDto> getSegments() { return segments; }
    public void setSegments(List<TranscriptSegmentDto> segments) { this.segments = segments; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


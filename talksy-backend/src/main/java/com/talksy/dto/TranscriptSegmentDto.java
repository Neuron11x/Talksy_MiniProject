package com.talksy.dto;

import java.time.Instant;

public class TranscriptSegmentDto {

    private Long id;
    private Long transcriptId;
    private Integer sequenceOrder;
    private String speakerLabel;
    private String speakerLabelSource;
    private Double speakerConfidence;
    private String speakerDisplayName;
    private String startTime;
    private String endTime;
    private String content;
    private Instant createdAt;

    public TranscriptSegmentDto() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getTranscriptId() { return transcriptId; }
    public void setTranscriptId(Long transcriptId) { this.transcriptId = transcriptId; }

    public Integer getSequenceOrder() { return sequenceOrder; }
    public void setSequenceOrder(Integer sequenceOrder) { this.sequenceOrder = sequenceOrder; }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public String getSpeakerLabelSource() { return speakerLabelSource; }
    public void setSpeakerLabelSource(String speakerLabelSource) { this.speakerLabelSource = speakerLabelSource; }

    public Double getSpeakerConfidence() { return speakerConfidence; }
    public void setSpeakerConfidence(Double speakerConfidence) { this.speakerConfidence = speakerConfidence; }

    public String getSpeakerDisplayName() { return speakerDisplayName; }
    public void setSpeakerDisplayName(String speakerDisplayName) { this.speakerDisplayName = speakerDisplayName; }

    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }

    public String getEndTime() { return endTime; }
    public void setEndTime(String endTime) { this.endTime = endTime; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

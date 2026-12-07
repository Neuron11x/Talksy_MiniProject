package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "transcript_segments")
public class TranscriptSegment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transcript_id", nullable = false)
    private Transcript transcript;

    @Column(name = "sequence_order", nullable = false)
    private Integer sequenceOrder;

    @Column(name = "speaker_label", length = 100)
    private String speakerLabel;

    @Column(name = "speaker_label_source", length = 32)
    private String speakerLabelSource;

    @Column(name = "speaker_confidence")
    private Double speakerConfidence;

    @Column(name = "start_time", length = 32)
    private String startTime;

    @Column(name = "end_time", length = 32)
    private String endTime;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public TranscriptSegment() {}

    public TranscriptSegment(Transcript transcript, Integer sequenceOrder, String speakerLabel,
                             String startTime, String endTime, String content) {
        this(transcript, sequenceOrder, speakerLabel, null, null, startTime, endTime, content);
    }

    public TranscriptSegment(Transcript transcript, Integer sequenceOrder, String speakerLabel,
                             String speakerLabelSource, Double speakerConfidence,
                             String startTime, String endTime, String content) {
        this.transcript = transcript;
        this.sequenceOrder = sequenceOrder;
        this.speakerLabel = speakerLabel;
        this.speakerLabelSource = speakerLabelSource;
        this.speakerConfidence = speakerConfidence;
        this.startTime = startTime;
        this.endTime = endTime;
        this.content = content;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    // Getters and Setters

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Transcript getTranscript() { return transcript; }
    public void setTranscript(Transcript transcript) { this.transcript = transcript; }

    public Integer getSequenceOrder() { return sequenceOrder; }
    public void setSequenceOrder(Integer sequenceOrder) { this.sequenceOrder = sequenceOrder; }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public String getSpeakerLabelSource() { return speakerLabelSource; }
    public void setSpeakerLabelSource(String speakerLabelSource) { this.speakerLabelSource = speakerLabelSource; }

    public Double getSpeakerConfidence() { return speakerConfidence; }
    public void setSpeakerConfidence(Double speakerConfidence) { this.speakerConfidence = speakerConfidence; }

    public String getStartTime() { return startTime; }
    public void setStartTime(String startTime) { this.startTime = startTime; }

    public String getEndTime() { return endTime; }
    public void setEndTime(String endTime) { this.endTime = endTime; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

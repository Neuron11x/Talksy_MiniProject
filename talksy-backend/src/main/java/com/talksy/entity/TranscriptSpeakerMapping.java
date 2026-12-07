package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "transcript_speaker_mappings", uniqueConstraints = {
    @UniqueConstraint(name = "uq_transcript_speaker", columnNames = {"transcript_id", "speaker_label"})
})
public class TranscriptSpeakerMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transcript_id", nullable = false)
    private Transcript transcript;

    @Column(name = "speaker_label", nullable = false, length = 100)
    private String speakerLabel;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id")
    private MeetingParticipant participant;

    @Column(name = "custom_display_label", length = 100)
    private String customDisplayLabel;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by_id", nullable = false)
    private User assignedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public TranscriptSpeakerMapping() {}

    public TranscriptSpeakerMapping(Transcript transcript, String speakerLabel,
                                  MeetingParticipant participant, String customDisplayLabel,
                                  User assignedBy) {
        this.transcript = transcript;
        this.speakerLabel = speakerLabel;
        this.participant = participant;
        this.customDisplayLabel = customDisplayLabel;
        this.assignedBy = assignedBy;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (updatedAt == null) updatedAt = Instant.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public String resolveDisplayName() {
        if (participant != null && participant.getUser() != null) {
            String name = participant.getUser().getDisplayName();
            if (name == null || name.isBlank()) {
                name = participant.getUser().getFullName();
            }
            if (name != null && !name.isBlank()) {
                return name;
            }
        }
        if (customDisplayLabel != null && !customDisplayLabel.isBlank()) {
            return customDisplayLabel;
        }
        return speakerLabel;
    }

    // Getters and Setters

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Transcript getTranscript() { return transcript; }
    public void setTranscript(Transcript transcript) { this.transcript = transcript; }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public MeetingParticipant getParticipant() { return participant; }
    public void setParticipant(MeetingParticipant participant) { this.participant = participant; }

    public String getCustomDisplayLabel() { return customDisplayLabel; }
    public void setCustomDisplayLabel(String customDisplayLabel) { this.customDisplayLabel = customDisplayLabel; }

    public User getAssignedBy() { return assignedBy; }
    public void setAssignedBy(User assignedBy) { this.assignedBy = assignedBy; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


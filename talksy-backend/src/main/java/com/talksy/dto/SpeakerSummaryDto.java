package com.talksy.dto;

public class SpeakerSummaryDto {

    private String speakerLabel;
    private int totalTurns;
    private double totalDurationSeconds;
    private Long participantId;
    private String participantName;
    private String customDisplayLabel;
    private String resolvedDisplayName;
    private boolean mapped;

    public SpeakerSummaryDto() {}

    public SpeakerSummaryDto(String speakerLabel, int totalTurns, double totalDurationSeconds,
                             Long participantId, String participantName,
                             String customDisplayLabel, String resolvedDisplayName,
                             boolean mapped) {
        this.speakerLabel = speakerLabel;
        this.totalTurns = totalTurns;
        this.totalDurationSeconds = totalDurationSeconds;
        this.participantId = participantId;
        this.participantName = participantName;
        this.customDisplayLabel = customDisplayLabel;
        this.resolvedDisplayName = resolvedDisplayName;
        this.mapped = mapped;
    }

    public String getSpeakerLabel() { return speakerLabel; }
    public void setSpeakerLabel(String speakerLabel) { this.speakerLabel = speakerLabel; }

    public int getTotalTurns() { return totalTurns; }
    public void setTotalTurns(int totalTurns) { this.totalTurns = totalTurns; }

    /** Alias for {@link #getTotalTurns()} — used by the React frontend. */
    public int getTurnCount() { return totalTurns; }

    public double getTotalDurationSeconds() { return totalDurationSeconds; }
    public void setTotalDurationSeconds(double totalDurationSeconds) { this.totalDurationSeconds = totalDurationSeconds; }

    public Long getParticipantId() { return participantId; }
    public void setParticipantId(Long participantId) { this.participantId = participantId; }

    public String getParticipantName() { return participantName; }
    public void setParticipantName(String participantName) { this.participantName = participantName; }

    public String getCustomDisplayLabel() { return customDisplayLabel; }
    public void setCustomDisplayLabel(String customDisplayLabel) { this.customDisplayLabel = customDisplayLabel; }

    public String getResolvedDisplayName() { return resolvedDisplayName; }
    public void setResolvedDisplayName(String resolvedDisplayName) { this.resolvedDisplayName = resolvedDisplayName; }

    /** Alias for {@link #getResolvedDisplayName()} — used by the React frontend. */
    public String getDisplayName() { return resolvedDisplayName; }

    public boolean isMapped() { return mapped; }
    public void setMapped(boolean mapped) { this.mapped = mapped; }
}


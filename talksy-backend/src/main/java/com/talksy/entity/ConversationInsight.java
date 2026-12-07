package com.talksy.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Persisted result of rule-based conversation analysis.
 *
 * <p>An insight is derived from a single source message (either a ChannelMessage or a
 * DirectMessage — exactly one of {@code sourceChannelMessage} / {@code sourceDmMessage}
 * is non-null) and carries a confidence score used to distinguish high-confidence
 * auto-created items from low-confidence review-only suggestions.
 *
 * <p><strong>This is extractive, rule-based analysis — not generative AI or LLM output.</strong>
 */
@Entity
@Table(name = "conversation_insights")
public class ConversationInsight {

    // -------------------------------------------------------------------------
    // Types
    // -------------------------------------------------------------------------

    public enum InsightType { TASK, DEADLINE, MEETING, EVENT, DECISION, SUMMARY }
    public enum SourceType  { CHANNEL_MESSAGE, DIRECT_MESSAGE, MEETING_TRANSCRIPT }
    public enum ReviewStatus { PENDING, ACCEPTED, DISMISSED }
    public enum ConfidenceLabel { HIGH, MEDIUM, LOW }

    // -------------------------------------------------------------------------
    // Identity
    // -------------------------------------------------------------------------

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // -------------------------------------------------------------------------
    // Scope
    // -------------------------------------------------------------------------

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    // -------------------------------------------------------------------------
    // Classification
    // -------------------------------------------------------------------------

    @Column(name = "insight_type", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private InsightType insightType;

    // -------------------------------------------------------------------------
    // Extracted content
    // -------------------------------------------------------------------------

    @Column(nullable = false, length = 500)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String detail;

    // -------------------------------------------------------------------------
    // Optional resolved entities
    // -------------------------------------------------------------------------

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;

    @Column(name = "event_date")
    private LocalDate eventDate;

    @Column(name = "event_time", length = 20)
    private String eventTime;

    // -------------------------------------------------------------------------
    // Confidence
    // -------------------------------------------------------------------------

    @Column(name = "confidence_score", nullable = false, precision = 4, scale = 3)
    private BigDecimal confidenceScore = BigDecimal.ZERO;

    @Column(name = "confidence_label", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private ConfidenceLabel confidenceLabel = ConfidenceLabel.LOW;

    // -------------------------------------------------------------------------
    // Source provenance
    // -------------------------------------------------------------------------

    @Column(name = "source_type", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private SourceType sourceType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_channel_message_id")
    private ChannelMessage sourceChannelMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_dm_id")
    private DirectMessage sourceDmMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_meeting_id")
    private Meeting sourceMeeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_transcript_segment_id")
    private TranscriptSegment sourceTranscriptSegment;

    @Column(name = "source_quote", columnDefinition = "TEXT")
    private String sourceQuote;

    /**
     * SHA-256 hex of normalised(lowercase-trimmed content) + sourceType + workspaceId.
     * Used to prevent duplicate insights when the same message is encountered
     * by both REST and STOMP paths.
     */
    /**
     * V4: NOT NULL enforced at DB level; application always sets this before persisting.
     * Back-fill via V4 migration handles legacy NULL rows.
     */
    @Column(name = "content_fingerprint", nullable = false, length = 64)
    private String contentFingerprint;

    /**
     * For SUMMARY insights: how many source messages were analyzed to produce this summary.
     * NULL for all other insight types.
     */
    @Column(name = "summary_source_count")
    private Integer summarySourceCount;

    // -------------------------------------------------------------------------
    // Review lifecycle
    // -------------------------------------------------------------------------

    @Column(name = "review_status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private ReviewStatus reviewStatus = ReviewStatus.PENDING;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_task_id")
    private Task linkedTask;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_reminder_id")
    private Reminder linkedReminder;

    // -------------------------------------------------------------------------
    // Timestamps
    // -------------------------------------------------------------------------

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public ConversationInsight() {}

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    // -------------------------------------------------------------------------
    // Getters / setters
    // -------------------------------------------------------------------------

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }

    public InsightType getInsightType() { return insightType; }
    public void setInsightType(InsightType insightType) { this.insightType = insightType; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }

    public User getAssignee() { return assignee; }
    public void setAssignee(User assignee) { this.assignee = assignee; }

    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }

    public String getEventTime() { return eventTime; }
    public void setEventTime(String eventTime) { this.eventTime = eventTime; }

    public BigDecimal getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }

    public ConfidenceLabel getConfidenceLabel() { return confidenceLabel; }
    public void setConfidenceLabel(ConfidenceLabel confidenceLabel) { this.confidenceLabel = confidenceLabel; }

    public SourceType getSourceType() { return sourceType; }
    public void setSourceType(SourceType sourceType) { this.sourceType = sourceType; }

    public ChannelMessage getSourceChannelMessage() { return sourceChannelMessage; }
    public void setSourceChannelMessage(ChannelMessage sourceChannelMessage) { this.sourceChannelMessage = sourceChannelMessage; }

    public DirectMessage getSourceDmMessage() { return sourceDmMessage; }
    public void setSourceDmMessage(DirectMessage sourceDmMessage) { this.sourceDmMessage = sourceDmMessage; }

    public Meeting getSourceMeeting() { return sourceMeeting; }
    public void setSourceMeeting(Meeting sourceMeeting) { this.sourceMeeting = sourceMeeting; }

    public TranscriptSegment getSourceTranscriptSegment() { return sourceTranscriptSegment; }
    public void setSourceTranscriptSegment(TranscriptSegment sourceTranscriptSegment) { this.sourceTranscriptSegment = sourceTranscriptSegment; }

    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }

    public String getContentFingerprint() { return contentFingerprint; }
    public void setContentFingerprint(String contentFingerprint) { this.contentFingerprint = contentFingerprint; }

    public ReviewStatus getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(ReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }

    public Task getLinkedTask() { return linkedTask; }
    public void setLinkedTask(Task linkedTask) { this.linkedTask = linkedTask; }

    public Reminder getLinkedReminder() { return linkedReminder; }
    public void setLinkedReminder(Reminder linkedReminder) { this.linkedReminder = linkedReminder; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Integer getSummarySourceCount() { return summarySourceCount; }
    public void setSummarySourceCount(Integer summarySourceCount) { this.summarySourceCount = summarySourceCount; }
}

package com.talksy.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "action_suggestions",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_as_workspace_fingerprint", columnNames = {"workspace_id", "dedup_fingerprint"})
    }
)
public class ActionSuggestion {

    public enum SourceType {
        CHANNEL_MESSAGE,
        DIRECT_MESSAGE
    }

    public enum ActionType {
        TASK,
        MEETING,
        REMINDER
    }

    public enum LifecycleStatus {
        PENDING,
        NEEDS_DETAILS,
        ACCEPTED,
        REJECTED,
        EXPIRED
    }

    public enum ConfidenceLabel {
        HIGH,
        MEDIUM,
        LOW
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    @Column(name = "source_type", nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private SourceType sourceType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "channel_id")
    private Channel channel;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "direct_conversation_id")
    private DirectConversation directConversation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_channel_message_id")
    private ChannelMessage primaryChannelMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_dm_message_id")
    private DirectMessage primaryDmMessage;

    @Column(name = "source_message_ids_json", columnDefinition = "TEXT")
    private String sourceMessageIdsJson;

    @Column(name = "source_excerpt", columnDefinition = "TEXT")
    private String sourceExcerpt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_author_id")
    private User sourceAuthor;

    @Column(name = "action_type", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private ActionType actionType;

    @Column(name = "lifecycle_status", nullable = false, length = 24)
    @Enumerated(EnumType.STRING)
    private LifecycleStatus lifecycleStatus = LifecycleStatus.PENDING;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, length = 20)
    private String priority = "MEDIUM";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "suggested_assignee_id")
    private User suggestedAssignee;

    @Column(name = "suggested_assignee_name", length = 150)
    private String suggestedAssigneeName;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "due_time", length = 20)
    private String dueTime;

    @Column(name = "proposed_start_time")
    private LocalDateTime proposedStartTime;

    @Column(name = "proposed_end_time")
    private LocalDateTime proposedEndTime;

    @Column(nullable = false, length = 64)
    private String timezone = "Asia/Kolkata";

    @Column(name = "participant_ids_json", columnDefinition = "TEXT")
    private String participantIdsJson;

    @Column(name = "missing_fields_json", columnDefinition = "TEXT")
    private String missingFieldsJson;

    @Column(name = "clarification_prompt", length = 500)
    private String clarificationPrompt;

    @Column(name = "confidence_score", nullable = false, precision = 4, scale = 3)
    private BigDecimal confidenceScore = BigDecimal.ZERO;

    @Column(name = "confidence_label", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private ConfidenceLabel confidenceLabel = ConfidenceLabel.MEDIUM;

    @Column(length = 500)
    private String reasoning;

    @Column(name = "dedup_fingerprint", nullable = false, length = 64)
    private String dedupFingerprint;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_insight_id")
    private ConversationInsight sourceInsight;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_task_id")
    private Task createdTask;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_meeting_id")
    private Meeting createdMeeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_id")
    private User reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ActionSuggestion() {}

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (lifecycleStatus == null) lifecycleStatus = LifecycleStatus.PENDING;
        if (priority == null || priority.isBlank()) priority = "MEDIUM";
        if (timezone == null || timezone.isBlank()) timezone = "Asia/Kolkata";
        if (confidenceScore == null) confidenceScore = BigDecimal.ZERO;
        if (confidenceLabel == null) confidenceLabel = ConfidenceLabel.MEDIUM;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }

    public SourceType getSourceType() { return sourceType; }
    public void setSourceType(SourceType sourceType) { this.sourceType = sourceType; }

    public Channel getChannel() { return channel; }
    public void setChannel(Channel channel) { this.channel = channel; }

    public DirectConversation getDirectConversation() { return directConversation; }
    public void setDirectConversation(DirectConversation directConversation) { this.directConversation = directConversation; }

    public ChannelMessage getPrimaryChannelMessage() { return primaryChannelMessage; }
    public void setPrimaryChannelMessage(ChannelMessage primaryChannelMessage) { this.primaryChannelMessage = primaryChannelMessage; }

    public DirectMessage getPrimaryDmMessage() { return primaryDmMessage; }
    public void setPrimaryDmMessage(DirectMessage primaryDmMessage) { this.primaryDmMessage = primaryDmMessage; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }

    public String getSourceExcerpt() { return sourceExcerpt; }
    public void setSourceExcerpt(String sourceExcerpt) { this.sourceExcerpt = sourceExcerpt; }

    public User getSourceAuthor() { return sourceAuthor; }
    public void setSourceAuthor(User sourceAuthor) { this.sourceAuthor = sourceAuthor; }

    public ActionType getActionType() { return actionType; }
    public void setActionType(ActionType actionType) { this.actionType = actionType; }

    public LifecycleStatus getLifecycleStatus() { return lifecycleStatus; }
    public void setLifecycleStatus(LifecycleStatus lifecycleStatus) { this.lifecycleStatus = lifecycleStatus; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public User getSuggestedAssignee() { return suggestedAssignee; }
    public void setSuggestedAssignee(User suggestedAssignee) { this.suggestedAssignee = suggestedAssignee; }

    public String getSuggestedAssigneeName() { return suggestedAssigneeName; }
    public void setSuggestedAssigneeName(String suggestedAssigneeName) { this.suggestedAssigneeName = suggestedAssigneeName; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public String getDueTime() { return dueTime; }
    public void setDueTime(String dueTime) { this.dueTime = dueTime; }

    public LocalDateTime getProposedStartTime() { return proposedStartTime; }
    public void setProposedStartTime(LocalDateTime proposedStartTime) { this.proposedStartTime = proposedStartTime; }

    public LocalDateTime getProposedEndTime() { return proposedEndTime; }
    public void setProposedEndTime(LocalDateTime proposedEndTime) { this.proposedEndTime = proposedEndTime; }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public String getParticipantIdsJson() { return participantIdsJson; }
    public void setParticipantIdsJson(String participantIdsJson) { this.participantIdsJson = participantIdsJson; }

    public String getMissingFieldsJson() { return missingFieldsJson; }
    public void setMissingFieldsJson(String missingFieldsJson) { this.missingFieldsJson = missingFieldsJson; }

    public String getClarificationPrompt() { return clarificationPrompt; }
    public void setClarificationPrompt(String clarificationPrompt) { this.clarificationPrompt = clarificationPrompt; }

    public BigDecimal getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }

    public ConfidenceLabel getConfidenceLabel() { return confidenceLabel; }
    public void setConfidenceLabel(ConfidenceLabel confidenceLabel) { this.confidenceLabel = confidenceLabel; }

    public String getReasoning() { return reasoning; }
    public void setReasoning(String reasoning) { this.reasoning = reasoning; }

    public String getDedupFingerprint() { return dedupFingerprint; }
    public void setDedupFingerprint(String dedupFingerprint) { this.dedupFingerprint = dedupFingerprint; }

    public ConversationInsight getSourceInsight() { return sourceInsight; }
    public void setSourceInsight(ConversationInsight sourceInsight) { this.sourceInsight = sourceInsight; }

    public Task getCreatedTask() { return createdTask; }
    public void setCreatedTask(Task createdTask) { this.createdTask = createdTask; }

    public Meeting getCreatedMeeting() { return createdMeeting; }
    public void setCreatedMeeting(Meeting createdMeeting) { this.createdMeeting = createdMeeting; }

    public User getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(User reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}


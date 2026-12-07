package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "tasks")
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, length = 50)
    private String status = "PENDING";

    @Column(nullable = false, length = 50)
    private String priority = "MEDIUM";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_id")
    private User creator;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "due_time", length = 20)
    private String dueTime;

    @Column(name = "channel_tag", length = 100)
    private String channelTag;

    @Column(nullable = false, length = 50)
    private String source = "MANUAL";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_message_id")
    private ChannelMessage sourceMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_dm_id")
    private DirectMessage sourceDmMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_meeting_id")
    private Meeting sourceMeeting;

    @Column(name = "source_quote", columnDefinition = "TEXT")
    private String sourceQuote;

    @Column(name = "source_channel_name", length = 100)
    private String sourceChannelName;

    @Column(name = "source_author_name", length = 100)
    private String sourceAuthorName;

    @Column(name = "source_timestamp", length = 50)
    private String sourceTimestamp;

    @Column(name = "source_message_ids_json", columnDefinition = "TEXT")
    private String sourceMessageIdsJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Task() {}

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (updatedAt == null) {
            updatedAt = Instant.now();
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public User getAssignee() { return assignee; }
    public void setAssignee(User assignee) { this.assignee = assignee; }

    public User getCreator() { return creator; }
    public void setCreator(User creator) { this.creator = creator; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public String getDueTime() { return dueTime; }
    public void setDueTime(String dueTime) { this.dueTime = dueTime; }

    public String getChannelTag() { return channelTag; }
    public void setChannelTag(String channelTag) { this.channelTag = channelTag; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public ChannelMessage getSourceMessage() { return sourceMessage; }
    public void setSourceMessage(ChannelMessage sourceMessage) { this.sourceMessage = sourceMessage; }

    public DirectMessage getSourceDmMessage() { return sourceDmMessage; }
    public void setSourceDmMessage(DirectMessage sourceDmMessage) { this.sourceDmMessage = sourceDmMessage; }

    public Meeting getSourceMeeting() { return sourceMeeting; }
    public void setSourceMeeting(Meeting sourceMeeting) { this.sourceMeeting = sourceMeeting; }

    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }

    public String getSourceChannelName() { return sourceChannelName; }
    public void setSourceChannelName(String sourceChannelName) { this.sourceChannelName = sourceChannelName; }

    public String getSourceAuthorName() { return sourceAuthorName; }
    public void setSourceAuthorName(String sourceAuthorName) { this.sourceAuthorName = sourceAuthorName; }

    public String getSourceTimestamp() { return sourceTimestamp; }
    public void setSourceTimestamp(String sourceTimestamp) { this.sourceTimestamp = sourceTimestamp; }

    public String getSourceMessageIdsJson() { return sourceMessageIdsJson; }
    public void setSourceMessageIdsJson(String sourceMessageIdsJson) { this.sourceMessageIdsJson = sourceMessageIdsJson; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

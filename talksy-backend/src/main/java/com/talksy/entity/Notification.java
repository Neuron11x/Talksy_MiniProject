package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "notifications")
public class Notification {

    public enum NotificationType {
        TASK_ASSIGNED,
        TASK_CREATED,
        MEETING_SCHEDULED,
        MEETING_INVITE,
        SUGGESTION_DETECTED,
        REMINDER,
        MENTION,
        GENERAL
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id")
    private Workspace workspace;

    @Column(nullable = false, length = 40)
    @Enumerated(EnumType.STRING)
    private NotificationType type = NotificationType.GENERAL;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "is_read", nullable = false)
    private Boolean isRead = false;

    @Column(name = "link_path", length = 500)
    private String linkPath;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "related_task_id")
    private Task relatedTask;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "related_meeting_id")
    private Meeting relatedMeeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "related_suggestion_id")
    private ActionSuggestion relatedSuggestion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Notification() {}

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (isRead == null) isRead = false;
        if (type == null) type = NotificationType.GENERAL;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }

    public NotificationType getType() { return type; }
    public void setType(NotificationType type) { this.type = type; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public Boolean getIsRead() { return isRead; }
    public void setIsRead(Boolean isRead) { this.isRead = isRead; }

    public String getLinkPath() { return linkPath; }
    public void setLinkPath(String linkPath) { this.linkPath = linkPath; }

    public Task getRelatedTask() { return relatedTask; }
    public void setRelatedTask(Task relatedTask) { this.relatedTask = relatedTask; }

    public Meeting getRelatedMeeting() { return relatedMeeting; }
    public void setRelatedMeeting(Meeting relatedMeeting) { this.relatedMeeting = relatedMeeting; }

    public ActionSuggestion getRelatedSuggestion() { return relatedSuggestion; }
    public void setRelatedSuggestion(ActionSuggestion relatedSuggestion) { this.relatedSuggestion = relatedSuggestion; }

    public User getActor() { return actor; }
    public void setActor(User actor) { this.actor = actor; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}


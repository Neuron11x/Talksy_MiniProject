package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "action_suggestion_dismissals",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_asd_suggestion_user", columnNames = {"suggestion_id", "user_id"})
    }
)
public class ActionSuggestionDismissal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "suggestion_id", nullable = false)
    private ActionSuggestion suggestion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "dismissed_at", nullable = false, updatable = false)
    private Instant dismissedAt;

    public ActionSuggestionDismissal() {}

    public ActionSuggestionDismissal(ActionSuggestion suggestion, User user) {
        this.suggestion = suggestion;
        this.user = user;
        this.dismissedAt = Instant.now();
    }

    @PrePersist
    protected void onCreate() {
        if (dismissedAt == null) {
            dismissedAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public ActionSuggestion getSuggestion() { return suggestion; }
    public void setSuggestion(ActionSuggestion suggestion) { this.suggestion = suggestion; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public Instant getDismissedAt() { return dismissedAt; }
    public void setDismissedAt(Instant dismissedAt) { this.dismissedAt = dismissedAt; }
}


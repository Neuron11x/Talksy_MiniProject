package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@Table(name = "meeting_participants", uniqueConstraints = {
    @UniqueConstraint(name = "uq_meeting_user", columnNames = {"meeting_id", "user_id"})
})
public class MeetingParticipant {

    public enum ParticipantRole {
        HOST,
        ATTENDEE,
        ORGANIZER,
        PRESENTER
    }

    public enum ParticipantStatus {
        INVITED,
        ACCEPTED,
        DECLINED,
        ATTENDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meeting_id", nullable = false)
    private Meeting meeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private ParticipantRole role = ParticipantRole.ATTENDEE;

    @Column(nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    private ParticipantStatus status = ParticipantStatus.INVITED;

    @Column(name = "joined_at")
    private LocalDateTime joinedAt;

    @Column(name = "left_at")
    private LocalDateTime leftAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public MeetingParticipant() {}

    public MeetingParticipant(Meeting meeting, User user, ParticipantRole role, ParticipantStatus status) {
        this.meeting = meeting;
        this.user = user;
        this.role = role != null ? role : ParticipantRole.ATTENDEE;
        this.status = status != null ? status : ParticipantStatus.INVITED;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    // Getters and Setters

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Meeting getMeeting() { return meeting; }
    public void setMeeting(Meeting meeting) { this.meeting = meeting; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public ParticipantRole getRole() { return role; }
    public void setRole(ParticipantRole role) { this.role = role; }

    public ParticipantStatus getStatus() { return status; }
    public void setStatus(ParticipantStatus status) { this.status = status; }

    public LocalDateTime getJoinedAt() { return joinedAt; }
    public void setJoinedAt(LocalDateTime joinedAt) { this.joinedAt = joinedAt; }

    public LocalDateTime getLeftAt() { return leftAt; }
    public void setLeftAt(LocalDateTime leftAt) { this.leftAt = leftAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}


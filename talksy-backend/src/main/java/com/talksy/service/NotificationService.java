package com.talksy.service;

import com.talksy.dto.NotificationDto;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.ActionSuggestion;
import com.talksy.entity.Meeting;
import com.talksy.entity.Notification;
import com.talksy.entity.Task;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public NotificationService(NotificationRepository notificationRepository,
                               SimpMessagingTemplate messagingTemplate) {
        this.notificationRepository = notificationRepository;
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public NotificationDto createNotification(User recipient,
                                              Workspace workspace,
                                              Notification.NotificationType type,
                                              String title,
                                              String body,
                                              String linkPath,
                                              Task relatedTask,
                                              Meeting relatedMeeting,
                                              ActionSuggestion relatedSuggestion,
                                              User actor) {
        if (recipient == null) {
            return null;
        }
        Notification notification = new Notification();
        notification.setUser(recipient);
        notification.setWorkspace(workspace);
        notification.setType(type != null ? type : Notification.NotificationType.GENERAL);
        notification.setTitle(title != null ? title.trim() : "Notification");
        notification.setBody(body != null ? body.trim() : "");
        notification.setLinkPath(linkPath);
        notification.setRelatedTask(relatedTask);
        notification.setRelatedMeeting(relatedMeeting);
        notification.setRelatedSuggestion(relatedSuggestion);
        notification.setActor(actor);
        notification.setIsRead(false);

        Notification saved = notificationRepository.save(notification);
        NotificationDto dto = toDto(saved);
        pushRealtime(recipient, dto);
        return dto;
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> getNotifications(Boolean unreadOnly, User currentUser) {
        List<Notification> rows = Boolean.TRUE.equals(unreadOnly)
                ? notificationRepository.findUnreadByUserId(currentUser.getId())
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(currentUser.getId());
        return rows.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(User currentUser) {
        return notificationRepository.countByUserIdAndIsReadFalse(currentUser.getId());
    }

    @Transactional
    public NotificationDto markAsRead(Long notificationId, User currentUser) {
        Notification notification = findOwnedNotification(notificationId, currentUser);
        if (!Boolean.TRUE.equals(notification.getIsRead())) {
            notification.setIsRead(true);
            notification = notificationRepository.save(notification);
        }
        return toDto(notification);
    }

    @Transactional
    public int markAllAsRead(User currentUser) {
        return notificationRepository.markAllReadByUserId(currentUser.getId());
    }

    @Transactional
    public void deleteNotification(Long notificationId, User currentUser) {
        Notification notification = findOwnedNotification(notificationId, currentUser);
        notificationRepository.delete(notification);
    }

    private Notification findOwnedNotification(Long notificationId, User currentUser) {
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", "id", notificationId));
        if (!notification.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("Access denied: you do not own this notification");
        }
        return notification;
    }

    private void pushRealtime(User recipient, NotificationDto dto) {
        try {
            messagingTemplate.convertAndSendToUser(
                    recipient.getEmail(),
                    "/queue/notifications",
                    dto
            );
        } catch (Exception ex) {
            log.warn("Notification STOMP push failed for user {}: {}", recipient.getId(), ex.getMessage());
        }
    }

    public NotificationDto toDto(Notification n) {
        NotificationDto dto = new NotificationDto();
        dto.setId(n.getId());
        dto.setWorkspaceId(n.getWorkspace() != null ? n.getWorkspace().getId() : null);
        dto.setType(n.getType() != null ? n.getType().name() : null);
        dto.setTitle(n.getTitle());
        dto.setBody(n.getBody());
        dto.setIsRead(n.getIsRead());
        dto.setLinkPath(n.getLinkPath());
        dto.setRelatedTaskId(n.getRelatedTask() != null ? n.getRelatedTask().getId() : null);
        dto.setRelatedMeetingId(n.getRelatedMeeting() != null ? n.getRelatedMeeting().getId() : null);
        dto.setRelatedSuggestionId(n.getRelatedSuggestion() != null ? n.getRelatedSuggestion().getId() : null);
        if (n.getActor() != null) {
            User a = n.getActor();
            dto.setActor(new UserSummaryDto(
                    a.getId(),
                    a.getEmail(),
                    a.getFullName(),
                    a.getDisplayName(),
                    a.getInitials(),
                    a.getAvatarColor()
            ));
        }
        dto.setCreatedAt(n.getCreatedAt());
        return dto;
    }
}


package com.talksy.service;

import com.talksy.dto.UserPresenceDto;
import com.talksy.entity.User;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory presence service tracking live WebSocket sessions per user.
 *
 * <h3>Multi-Session Policy</h3>
 * <ul>
 *   <li>When a user connects their first active session (transitions 0 -> 1),
 *       they become ONLINE and an ONLINE event is broadcast to their workspaces.</li>
 *   <li>Opening subsequent tabs/devices (sessions 2, 3...) keeps the user ONLINE
 *       without duplicate broadcasts.</li>
 *   <li>Closing a secondary session does NOT mark the user OFFLINE.</li>
 *   <li>When the last active session closes (transitions 1 -> 0), the user becomes
 *       OFFLINE and an OFFLINE event is broadcast to their workspaces.</li>
 * </ul>
 */
@Service
public class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);

    // userId -> Set of sessionIds
    private final Map<Long, Set<String>> userSessions = new ConcurrentHashMap<>();
    // sessionId -> userId
    private final Map<String, Long> sessionToUser = new ConcurrentHashMap<>();
    // userId -> cached User details for safe offline broadcast without DB transactions
    private final Map<Long, User> userCache = new ConcurrentHashMap<>();

    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public PresenceService(
            WorkspaceMembershipRepository workspaceMembershipRepository,
            UserRepository userRepository,
            SimpMessagingTemplate messagingTemplate) {
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * Registers a newly authenticated WebSocket session.
     */
    public synchronized void registerSession(User user, String sessionId) {
        if (user == null || sessionId == null) {
            return;
        }

        Long userId = user.getId();
        sessionToUser.put(sessionId, userId);
        userCache.put(userId, user);

        Set<String> sessions = userSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet());
        boolean isFirstSession = sessions.isEmpty();
        sessions.add(sessionId);

        if (isFirstSession) {
            log.info("User {} (id={}) is now ONLINE (sessionId={})", user.getEmail(), userId, sessionId);
            broadcastPresenceChange(user, "ONLINE");
        } else {
            log.debug("User {} (id={}) added concurrent session {} (total active={})",
                    user.getEmail(), userId, sessionId, sessions.size());
        }
    }

    /**
     * Unregisters a WebSocket session on disconnect.
     * Idempotent and safe against duplicate disconnect notifications.
     */
    public synchronized void unregisterSession(String sessionId) {
        if (sessionId == null) {
            return;
        }

        Long userId = sessionToUser.remove(sessionId);
        if (userId == null) {
            // Either already handled or session was not authenticated
            return;
        }

        Set<String> sessions = userSessions.get(userId);
        if (sessions != null) {
            sessions.remove(sessionId);
            if (sessions.isEmpty()) {
                userSessions.remove(userId);
                User user = userCache.remove(userId);
                if (user == null) {
                    user = userRepository.findById(userId).orElse(null);
                }

                if (user != null) {
                    log.info("User {} (id={}) is now OFFLINE (last session={})", user.getEmail(), userId, sessionId);
                    broadcastPresenceChange(user, "OFFLINE");
                }
            } else {
                log.debug("User id={} closed session {} (remaining active={})", userId, sessionId, sessions.size());
            }
        }
    }

    /**
     * Listens to Spring WebSocket disconnect events.
     */
    @EventListener
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        unregisterSession(event.getSessionId());
    }

    /**
     * Returns true if the user has at least one active WebSocket session.
     */
    public boolean isUserOnline(Long userId) {
        if (userId == null) return false;
        Set<String> sessions = userSessions.get(userId);
        return sessions != null && !sessions.isEmpty();
    }

    /**
     * Returns an initial presence snapshot for all members of the given workspace.
     */
    public List<UserPresenceDto> getWorkspacePresence(Long workspaceId, User currentUser) {
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, currentUser.getId())) {
            throw new AccessDeniedException("You are not a member of workspace " + workspaceId);
        }

        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByWorkspaceIdWithUser(workspaceId);
        Instant now = Instant.now();

        return memberships.stream().map(wm -> {
            User u = wm.getUser();
            String status = isUserOnline(u.getId()) ? "ONLINE" : "OFFLINE";
            return new UserPresenceDto(
                    u.getId(),
                    u.getEmail(),
                    u.getFullName(),
                    u.getDisplayName(),
                    u.getInitials(),
                    u.getAvatarColor(),
                    wm.getRole(),
                    status,
                    now
            );
        }).toList();
    }

    /**
     * Broadcasts presence change to all workspaces where the user is an active member.
     */
    private void broadcastPresenceChange(User user, String status) {
        UserPresenceDto event = new UserPresenceDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getDisplayName(),
                user.getInitials(),
                user.getAvatarColor(),
                user.getRole(),
                status,
                Instant.now()
        );

        try {
            List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByUserId(user.getId());
            for (WorkspaceMembership wm : memberships) {
                Long workspaceId = wm.getWorkspace().getId();
                String destination = "/topic/workspaces/" + workspaceId + "/presence";
                messagingTemplate.convertAndSend(destination, event);
                log.debug("Broadcasted presence {} for user {} to {}", status, user.getEmail(), destination);
            }
        } catch (Exception ex) {
            log.error("Failed to broadcast presence update for user {}", user.getId(), ex);
        }
    }

    /**
     * Clears all in-memory presence tracking (used in test teardown).
     */
    public synchronized void reset() {
        userSessions.clear();
        sessionToUser.clear();
        userCache.clear();
    }
}

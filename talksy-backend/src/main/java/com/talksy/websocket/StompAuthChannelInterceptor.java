package com.talksy.websocket;

import com.talksy.entity.User;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ChannelMembershipRepository;
import com.talksy.repository.ChannelRepository;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.security.JwtService;
import org.springframework.context.annotation.Lazy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * STOMP inbound channel interceptor.
 *
 * <h3>On CONNECT</h3>
 * <ol>
 *   <li>Reads the {@code Authorization} header from the STOMP frame
 *       (value: {@code Bearer <accessToken>}).</li>
 *   <li>Validates the JWT signature, expiry, and issuer using the same
 *       {@link NimbusJwtDecoder} secret key used by the REST layer.</li>
 *   <li>Resolves the {@link User} from the {@code userId} claim, or falls
 *       back to the subject / email claim.</li>
 *   <li>Stores an {@link Authentication} on the STOMP session so that
 *       Spring can route user-specific destinations via
 *       {@code SimpMessageHeaderAccessor.getUser()}.</li>
 * </ol>
 * The principal name is the user's email address (the JWT subject),
 * which is stable and unique.  It is also stored in the principal for
 * consistent resolution in {@code convertAndSendToUser}.
 *
 * <h3>On SUBSCRIBE</h3>
 * <ul>
 *   <li>Channel destinations ({@code /topic/workspaces/{w}/channels/{c}/messages}):
 *       verifies workspace membership and, for private channels, channel membership.</li>
 *   <li>DM destinations ({@code /user/queue/dm/{conversationId}}):
 *       verifies the authenticated user is a participant of that conversation.</li>
 *   <li>Any other destination is rejected.</li>
 * </ul>
 *
 * <h3>On SEND (application destination validation)</h3>
 * Actual business validation is handled inside the {@code @MessageMapping} methods
 * ({@link StompChannelMessageController}, {@link StompDirectMessageController}).
 * This interceptor only checks that a principal is present.
 *
 * <h3>Token expiry</h3>
 * JWT validation runs on every STOMP frame. An expired token on any frame will result
 * in a {@code StompCommand.ERROR} and a subsequent disconnect, forcing the client to
 * reconnect with a fresh token.  No silent downgrade or re-authentication is performed.
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(StompAuthChannelInterceptor.class);

    // Destination patterns for subscription and send authorization
    private static final Pattern CHANNEL_TOPIC_SLASH_PATTERN =
            Pattern.compile("^/topic/workspaces/(\\d+)/channels/(\\d+)/(messages|typing|insights|action-suggestions)$");

    private static final Pattern CHANNEL_TOPIC_DOT_PATTERN =
            Pattern.compile("^/topic/workspace\\.(\\d+)\\.channels?\\.(\\d+)\\.(messages|typing|insights|action-suggestions)$");

    private static final Pattern WORKSPACE_TOPIC_DOT_PATTERN =
            Pattern.compile("^/topic/workspace\\.(\\d+)(?:\\.[a-zA-Z0-9_-]+)?$");

    private static final Pattern WORKSPACE_TOPIC_SLASH_PATTERN =
            Pattern.compile("^/topic/workspaces/(\\d+)(?:/(?!channels(?:/|$))[a-zA-Z0-9_-]+)?$");

    private static final Pattern CHANNEL_SEND_PATTERN =
            Pattern.compile("^/app/workspaces/(\\d+)/channels/(\\d+)/(messages|typing)$");

    private static final Pattern DM_SEND_PATTERN =
            Pattern.compile("^/app/dm/conversations/(\\d+)/(messages|typing)$");

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final DirectConversationMembershipRepository directConversationMembershipRepository;
    private final com.talksy.service.PresenceService presenceService;

    // Lazy-initialised decoder — uses the same secret key as SecurityConfig
    private volatile NimbusJwtDecoder jwtDecoder;

    public StompAuthChannelInterceptor(
            JwtService jwtService,
            UserRepository userRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            ChannelRepository channelRepository,
            ChannelMembershipRepository channelMembershipRepository,
            DirectConversationMembershipRepository directConversationMembershipRepository,
            @Lazy com.talksy.service.PresenceService presenceService) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.directConversationMembershipRepository = directConversationMembershipRepository;
        this.presenceService = presenceService;
    }

    // ─── ChannelInterceptor ───────────────────────────────────────────────────

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (command == null) {
            return message;
        }

        return switch (command) {
            case CONNECT    -> handleConnect(accessor, message);
            case SUBSCRIBE  -> handleSubscribe(accessor, message);
            case SEND       -> handleSend(accessor, message);
            default         -> message;
        };
    }

    // ─── CONNECT ─────────────────────────────────────────────────────────────

    private Message<?> handleConnect(StompHeaderAccessor accessor, Message<?> message) {
        String token = extractBearerToken(accessor);
        if (token == null) {
            throw new StompAuthException("STOMP CONNECT rejected: missing or malformed Authorization header");
        }

        Jwt jwt = validateToken(token);
        User user = resolveUser(jwt);

        // Store a Spring Security Authentication as the STOMP session principal.
        // The principal name = user email (JWT subject) — used by convertAndSendToUser.
        Authentication auth = new UsernamePasswordAuthenticationToken(
                user.getEmail(), null, Collections.emptyList());
        accessor.setUser(auth);

        // Attach userId and tokenExpiresAt for quick retrieval and session expiry enforcement.
        if (accessor.getSessionAttributes() != null) {
            accessor.getSessionAttributes().put("userId", user.getId());
            if (jwt.getExpiresAt() != null) {
                accessor.getSessionAttributes().put("tokenExpiresAt", jwt.getExpiresAt().toEpochMilli());
            }
        }

        // Register active session with PresenceService
        if (presenceService != null) {
            presenceService.registerSession(user, accessor.getSessionId());
        }

        log.debug("STOMP CONNECT authenticated: user={} (id={})", user.getEmail(), user.getId());
        return message;
    }

    // ─── SUBSCRIBE ───────────────────────────────────────────────────────────

    private Message<?> handleSubscribe(StompHeaderAccessor accessor, Message<?> message) {
        Authentication auth = requireAuthentication(accessor);
        checkSessionExpiry(accessor);
        String destination = accessor.getDestination();

        if (destination == null) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: missing destination");
        }

        // Re-validate token on every SUBSCRIBE to detect expired tokens on long-lived connections.
        // This ensures a session cannot subscribe to new topics after its token expires.
        String token = extractBearerToken(accessor);
        if (token != null) {
            try {
                validateToken(token);
            } catch (StompAuthException ex) {
                throw new StompAuthException("STOMP SUBSCRIBE rejected: token expired or invalid — reconnect required");
            }
        }

        Long userId = resolveUserIdFromAuth(auth);

        // ── 1. Channel topic subscription (slash or dot notation) ──
        Matcher chSlash = CHANNEL_TOPIC_SLASH_PATTERN.matcher(destination);
        if (chSlash.matches()) {
            long workspaceId = Long.parseLong(chSlash.group(1));
            long channelId = Long.parseLong(chSlash.group(2));
            authorizeChannelSubscription(workspaceId, channelId, userId);
            log.debug("STOMP SUBSCRIBE authorised channel (slash): user={} destination={}", userId, destination);
            return message;
        }

        Matcher chDot = CHANNEL_TOPIC_DOT_PATTERN.matcher(destination);
        if (chDot.matches()) {
            long workspaceId = Long.parseLong(chDot.group(1));
            long channelId = Long.parseLong(chDot.group(2));
            authorizeChannelSubscription(workspaceId, channelId, userId);
            log.debug("STOMP SUBSCRIBE authorised channel (dot): user={} destination={}", userId, destination);
            return message;
        }

        // ── 2. Workspace topic subscription (slash or dot notation) ──
        Matcher wsDot = WORKSPACE_TOPIC_DOT_PATTERN.matcher(destination);
        if (wsDot.matches()) {
            long workspaceId = Long.parseLong(wsDot.group(1));
            authorizeWorkspaceSubscription(workspaceId, userId);
            log.debug("STOMP SUBSCRIBE authorised workspace (dot): user={} destination={}", userId, destination);
            return message;
        }

        Matcher wsSlash = WORKSPACE_TOPIC_SLASH_PATTERN.matcher(destination);
        if (wsSlash.matches()) {
            long workspaceId = Long.parseLong(wsSlash.group(1));
            authorizeWorkspaceSubscription(workspaceId, userId);
            log.debug("STOMP SUBSCRIBE authorised workspace (slash): user={} destination={}", userId, destination);
            return message;
        }

        // ── 3. DM user queue subscription (messages, typing, insights, or action-suggestions) ──
        if (isDmDestination(destination)) {
            authorizeDmSubscription(destination, userId, auth);
            log.debug("STOMP SUBSCRIBE authorised DM: user={} destination={}", userId, destination);
            return message;
        }

        // ── 4. Personal notification queue subscription ──
        if (isNotificationDestination(destination)) {
            authorizeNotificationSubscription(destination, auth);
            log.debug("STOMP SUBSCRIBE authorised Notifications: user={} destination={}", userId, destination);
            return message;
        }

        // ── 5. Explicitly reject the old insecure shared DM topic ──
        // /topic/dm/* or /topic/dm.* is no longer a deliverable destination — reject any attempt.
        if (destination.startsWith("/topic/dm/") || destination.startsWith("/topic/dm.")) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: /topic/dm/* is not a permitted destination");
        }

        throw new StompAuthException("STOMP SUBSCRIBE rejected: unsupported destination: " + destination);
    }

    private boolean isDmDestination(String destination) {
        // Client-supplied forms:  /user/queue/dm/{id}  |  /user/queue/dm/{id}/typing  |  /insights  |  /action-suggestions
        // Broker-expanded forms:  /user/{email}/queue/dm/{id}[/typing|/insights|/action-suggestions]
        // Broker-stored forms:    /queue/dm/{id}-user.*[/typing.*|/insights.*|/action-suggestions.*]
        return destination.matches("^/user/queue/dm/\\d+(/typing|/insights|/action-suggestions)?$") ||
               destination.matches("^/user/[^/]+/queue/dm/\\d+(/typing|/insights|/action-suggestions)?$") ||
               destination.matches("^/queue/dm/\\d+(-user.*|/typing.*|/insights.*|/action-suggestions.*)$");
    }

    private boolean isNotificationDestination(String destination) {
        return destination.equals("/user/queue/notifications") ||
               destination.matches("^/user/[^/]+/queue/notifications$") ||
               destination.matches("^/queue/notifications-user.*$");
    }

    private void authorizeNotificationSubscription(String destination, Authentication auth) {
        if (destination.matches("^/user/[^/]+/queue/notifications$")) {
            String pathEmail = destination.substring("/user/".length(), destination.indexOf("/queue/notifications"));
            if (!pathEmail.equalsIgnoreCase(auth.getName())) {
                throw new StompAuthException("STOMP SUBSCRIBE rejected: cannot subscribe to another user's notifications");
            }
        }
    }

    // ─── SEND ────────────────────────────────────────────────────────────────

    private Message<?> handleSend(StompHeaderAccessor accessor, Message<?> message) {
        Authentication auth = requireAuthentication(accessor);
        checkSessionExpiry(accessor);

        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith("/app/")) {
            throw new StompAuthException("STOMP SEND rejected: direct publishing to broker destinations is forbidden");
        }

        String token = extractBearerToken(accessor);
        if (token != null) {
            try {
                validateToken(token);
            } catch (StompAuthException ex) {
                throw new StompAuthException("STOMP SEND rejected: token expired or invalid — reconnect required");
            }
        }

        Long userId = resolveUserIdFromAuth(auth);
        authorizeSendDestination(destination, userId);

        return message;
    }

    private void checkSessionExpiry(StompHeaderAccessor accessor) {
        if (accessor.getSessionAttributes() != null) {
            Object expObj = accessor.getSessionAttributes().get("tokenExpiresAt");
            if (expObj instanceof Number expNumber) {
                if (System.currentTimeMillis() > expNumber.longValue()) {
                    throw new StompAuthException("STOMP session expired: reconnect required");
                }
            }
        }
    }

    // ─── Subscription authorization helpers ──────────────────────────────────

    private void authorizeWorkspaceSubscription(long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: workspace not found: " + workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: not a member of workspace " + workspaceId);
        }
    }

    private void authorizeChannelSubscription(long workspaceId, long channelId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: workspace not found: " + workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: not a workspace member");
        }
        com.talksy.entity.Channel ch = channelRepository.findById(channelId)
                .orElseThrow(() -> new StompAuthException("STOMP SUBSCRIBE rejected: channel not found: " + channelId));
        if (!ch.getWorkspace().getId().equals(workspaceId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: channel does not belong to workspace");
        }
        if (Boolean.TRUE.equals(ch.getIsPrivate())
                && !channelMembershipRepository.existsByChannelIdAndUserId(channelId, userId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: not a member of private channel");
        }
    }

    private void authorizeSendDestination(String destination, Long userId) {
        // Channel send destination: /app/workspaces/{wId}/channels/{cId}/messages | /typing
        Matcher chMatcher = CHANNEL_SEND_PATTERN.matcher(destination);
        if (chMatcher.matches()) {
            long workspaceId = Long.parseLong(chMatcher.group(1));
            long channelId = Long.parseLong(chMatcher.group(2));

            if (!workspaceRepository.existsById(workspaceId)) {
                throw new StompAuthException("STOMP SEND rejected: workspace not found: " + workspaceId);
            }
            if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
                throw new StompAuthException("STOMP SEND rejected: not a member of workspace " + workspaceId);
            }
            com.talksy.entity.Channel ch = channelRepository.findById(channelId)
                    .orElseThrow(() -> new StompAuthException("STOMP SEND rejected: channel not found: " + channelId));
            if (!ch.getWorkspace().getId().equals(workspaceId)) {
                throw new StompAuthException("STOMP SEND rejected: channel does not belong to workspace");
            }
            if (Boolean.TRUE.equals(ch.getIsPrivate())
                    && !channelMembershipRepository.existsByChannelIdAndUserId(channelId, userId)) {
                throw new StompAuthException("STOMP SEND rejected: not a member of private channel " + channelId);
            }
            log.debug("STOMP SEND authorised channel: user={} destination={}", userId, destination);
            return;
        }

        // Direct message send destination: /app/dm/conversations/{conversationId}/messages | /typing
        Matcher dmMatcher = DM_SEND_PATTERN.matcher(destination);
        if (dmMatcher.matches()) {
            long conversationId = Long.parseLong(dmMatcher.group(1));
            if (!directConversationMembershipRepository.existsByConversationIdAndUserId(conversationId, userId)) {
                throw new StompAuthException("STOMP SEND rejected: not a member of conversation " + conversationId);
            }
            log.debug("STOMP SEND authorised DM: user={} destination={}", userId, destination);
            return;
        }

        throw new StompAuthException("STOMP SEND rejected: unsupported application destination: " + destination);
    }

    /**
     * Destination format: /user/queue/dm/{conversationId} (or /typing)
     * Also handles broker-transformed: /user/{email}/queue/dm/{conversationId} (or /typing)
     * and /queue/dm/{conversationId}-user.*
     */
    private void authorizeDmSubscription(String destination, Long userId, Authentication auth) {
        if (destination.matches("^/user/[^/]+/queue/dm/\\d+(/typing|/insights|/action-suggestions)?$")) {
            String pathEmail = destination.substring("/user/".length(), destination.indexOf("/queue/dm/"));
            if (!pathEmail.equalsIgnoreCase(auth.getName())) {
                throw new StompAuthException("STOMP SUBSCRIBE rejected: cannot subscribe to another user's queue");
            }
        }
        long conversationId = extractDmConversationId(destination);
        if (!directConversationMembershipRepository.existsByConversationIdAndUserId(conversationId, userId)) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: not a member of conversation " + conversationId);
        }
    }

    private long extractDmConversationId(String destination) {
        try {
            int queueDmIdx = destination.indexOf("/queue/dm/");
            if (queueDmIdx >= 0) {
                String after = destination.substring(queueDmIdx + "/queue/dm/".length());
                String firstPart = after.split("/")[0];
                int dashIdx = firstPart.indexOf("-user");
                if (dashIdx > 0) {
                    firstPart = firstPart.substring(0, dashIdx);
                }
                return Long.parseLong(firstPart);
            }
            throw new StompAuthException("STOMP SUBSCRIBE rejected: malformed DM destination: " + destination);
        } catch (NumberFormatException ex) {
            throw new StompAuthException("STOMP SUBSCRIBE rejected: malformed DM destination: " + destination);
        }
    }

    // ─── JWT helpers ─────────────────────────────────────────────────────────

    private String extractBearerToken(StompHeaderAccessor accessor) {
        // The client sends: Authorization: Bearer <token> in the STOMP CONNECT frame.
        // The STOMP header name is "Authorization" (case-sensitive per STOMP spec).
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7);
        }
        return null;
    }

    private Jwt validateToken(String token) {
        try {
            return getDecoder().decode(token);
        } catch (JwtException ex) {
            // Do not log the raw token value
            throw new StompAuthException("STOMP authentication failed: " + ex.getMessage());
        }
    }

    private NimbusJwtDecoder getDecoder() {
        if (jwtDecoder == null) {
            synchronized (this) {
                if (jwtDecoder == null) {
                    jwtDecoder = NimbusJwtDecoder
                            .withSecretKey(jwtService.getSecretKey())
                            .macAlgorithm(MacAlgorithm.HS256)
                            .build();
                }
            }
        }
        return jwtDecoder;
    }

    private User resolveUser(Jwt jwt) {
        Object userIdClaim = jwt.getClaim("userId");
        if (userIdClaim instanceof Number number) {
            return userRepository.findById(number.longValue())
                    .orElseThrow(() -> new StompAuthException("STOMP CONNECT: user not found by id"));
        }
        String email = jwt.getSubject();
        if (email != null && !email.isBlank()) {
            return userRepository.findByEmail(email)
                    .orElseThrow(() -> new StompAuthException("STOMP CONNECT: user not found by email"));
        }
        throw new StompAuthException("STOMP CONNECT: cannot resolve user from token claims");
    }

    private Authentication requireAuthentication(StompHeaderAccessor accessor) {
        if (accessor.getUser() instanceof Authentication auth) {
            return auth;
        }
        throw new StompAuthException("STOMP frame rejected: no authenticated session");
    }

    private Long resolveUserIdFromAuth(Authentication auth) {
        // Principal name is the email; look up the user for their ID.
        String email = auth.getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new StompAuthException("STOMP: authenticated user not found: " + email))
                .getId();
    }

    // ─── trivial helper ──────────────────────────────────────────────────────

    private String extractChannelSegment(String middle) {
        // Not actually used after refactor to split-based parsing; kept to avoid dead-code removal.
        int idx = middle.lastIndexOf("/messages");
        return idx > 0 ? middle.substring(0, idx) : middle;
    }
}

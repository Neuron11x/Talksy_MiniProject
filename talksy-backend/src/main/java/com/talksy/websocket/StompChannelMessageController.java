package com.talksy.websocket;

import com.talksy.dto.ChannelMessageDto;
import com.talksy.dto.SendChannelMessageRequest;
import com.talksy.entity.User;
import com.talksy.repository.UserRepository;
import com.talksy.service.ChannelService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * STOMP controller for real-time channel messaging.
 *
 * <h3>Client → Server (application destination)</h3>
 * {@code /app/workspaces/{workspaceId}/channels/{channelId}/messages}
 *
 * <h3>Server → Client (broker destination)</h3>
 * {@code /topic/workspaces/{workspaceId}/channels/{channelId}/messages}
 *
 * <h3>Authorization model</h3>
 * <ol>
 *   <li>The principal is validated at CONNECT time by {@link StompAuthChannelInterceptor}.</li>
 *   <li>Workspace membership, channel access, and private-channel membership are enforced by
 *       the existing {@link ChannelService} methods — no duplicate rules here.</li>
 *   <li>The sender identity is derived from the server-side authentication principal, never
 *       from client-supplied headers or payload fields.</li>
 *   <li>The message is persisted <em>before</em> any broadcast happens. If persistence fails,
 *       no event is sent.</li>
 * </ol>
 *
 * <h3>REST co-existence</h3>
 * REST endpoints ({@code POST /api/workspaces/.../channels/.../messages}) continue to function
 * unchanged.  Messages sent via REST are persisted but NOT broadcast via STOMP; the frontend
 * should switch to STOMP sending for live conversations and use REST only for history loading.
 * This avoids the complexity of a dual-send event loop.
 */
@Controller
public class StompChannelMessageController {

    private static final Logger log = LoggerFactory.getLogger(StompChannelMessageController.class);

    private final ChannelService channelService;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public StompChannelMessageController(ChannelService channelService,
                                         UserRepository userRepository,
                                         SimpMessagingTemplate messagingTemplate) {
        this.channelService = channelService;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * Handles a STOMP SEND to {@code /app/workspaces/{workspaceId}/channels/{channelId}/messages}.
     *
     * <p>Steps:
     * <ol>
     *   <li>Validate the authenticated principal.</li>
     *   <li>Validate content via JSR-303 (@Valid).</li>
     *   <li>Delegate to {@link ChannelService#sendMessage} for authorization and persistence
     *       — workspace membership, channel access, and private-channel membership are all
     *       verified there.</li>
     *   <li>Broadcast the saved DTO to
     *       {@code /topic/workspaces/{workspaceId}/channels/{channelId}/messages}.</li>
     * </ol>
     *
     * <p>If any step throws, the exception propagates to Spring's messaging error handler, which
     * sends a STOMP ERROR frame to the client. The message is never persisted on failure.
     *
     * @param workspaceId workspace path variable
     * @param channelId   channel path variable
     * @param payload     client-supplied message body (content only)
     * @param principal   server-side authenticated principal (set by the interceptor)
     */
    @MessageMapping("/workspaces/{workspaceId}/channels/{channelId}/messages")
    public void sendChannelMessage(
            @DestinationVariable Long workspaceId,
            @DestinationVariable Long channelId,
            @Valid @Payload StompSendMessagePayload payload,
            Principal principal) {

        if (principal == null) {
            throw new StompAuthException("Unauthenticated SEND to channel destination");
        }

        String email = principal.getName();
        User sender = userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("Sender not found: " + email));

        // Build the same request object used by the REST API for consistency.
        SendChannelMessageRequest request = new SendChannelMessageRequest();
        request.setContent(payload.getContent());
        request.setAttachmentUrl(payload.getAttachmentUrl());
        request.setAttachmentName(payload.getAttachmentName());
        request.setAttachmentType(payload.getAttachmentType());
        request.setAttachmentSize(payload.getAttachmentSize());

        // Persist via existing service (validates workspace & channel membership).
        // Transaction commits before the broadcast below.
        ChannelMessageDto saved = channelService.sendMessage(workspaceId, channelId, request, sender);

        // Broadcast to all authorised subscribers of this channel.
        String destination = "/topic/workspaces/" + workspaceId + "/channels/" + channelId + "/messages";
        messagingTemplate.convertAndSend(destination, saved);

        log.debug("Channel message broadcast: user={} workspaceId={} channelId={} msgId={}",
                email, workspaceId, channelId, saved.getId());
    }

    /**
     * Handles a STOMP SEND to {@code /app/workspaces/{workspaceId}/channels/{channelId}/typing}.
     *
     * <p>Validates:
     * <ol>
     *   <li>Principal is authenticated.</li>
     *   <li>Caller has access to the channel (workspace & channel membership verified via
     *       {@link ChannelService#getChannel}).</li>
     *   <li>Payload carries only minimal typing boolean; never message content or draft text.</li>
     * </ol>
     * Broadcasts {@link ChannelTypingEvent} to
     * {@code /topic/workspaces/{workspaceId}/channels/{channelId}/typing}.
     * State is transient and never persisted.
     */
    @MessageMapping("/workspaces/{workspaceId}/channels/{channelId}/typing")
    public void sendChannelTyping(
            @DestinationVariable Long workspaceId,
            @DestinationVariable Long channelId,
            @Valid @Payload com.talksy.dto.TypingRequest payload,
            Principal principal) {

        if (principal == null) {
            throw new StompAuthException("Unauthenticated SEND to channel typing destination");
        }

        String email = principal.getName();
        User sender = userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("Sender not found: " + email));

        // Validates workspace membership, channel existence in workspace, and private channel access
        channelService.getChannel(workspaceId, channelId, sender);

        com.talksy.dto.ChannelTypingEvent event = new com.talksy.dto.ChannelTypingEvent(
                workspaceId,
                channelId,
                sender.getId(),
                sender.getFullName(),
                sender.getDisplayName(),
                Boolean.TRUE.equals(payload.getTyping()),
                java.time.Instant.now()
        );

        String destination = "/topic/workspaces/" + workspaceId + "/channels/" + channelId + "/typing";
        messagingTemplate.convertAndSend(destination, event);

        log.debug("Channel typing event broadcast: user={} workspaceId={} channelId={} typing={}",
                email, workspaceId, channelId, payload.getTyping());
    }
}

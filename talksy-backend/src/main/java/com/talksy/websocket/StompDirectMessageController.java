package com.talksy.websocket;

import com.talksy.dto.DirectMessageDto;
import com.talksy.dto.SendDirectMessageRequest;
import com.talksy.entity.User;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.UserRepository;
import com.talksy.service.DirectConversationService;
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
import java.util.List;

/**
 * STOMP controller for real-time direct messaging.
 *
 * <h3>Client → Server (application destination)</h3>
 * {@code /app/dm/conversations/{conversationId}/messages}
 *
 * <h3>Server → Client (user-specific queue)</h3>
 * Each conversation participant receives the event at:
 * {@code /user/{participantEmail}/queue/dm/{conversationId}}
 *
 * Spring's {@code SimpMessagingTemplate.convertAndSendToUser} automatically converts
 * {@code /user/queue/dm/{conversationId}} to the user-specific form above.
 *
 * <h3>Security guarantees</h3>
 * <ul>
 *   <li>Only conversation members can send messages (enforced by
 *       {@link DirectConversationService#sendMessage}).</li>
 *   <li>The message is delivered ONLY to the two conversation participants — not to a
 *       global topic that any authenticated user could subscribe to.</li>
 *   <li>Sender identity is derived from the server-side principal, never from the payload.</li>
 *   <li>Message is persisted before any delivery event.</li>
 * </ul>
 *
 * <h3>REST co-existence</h3>
 * REST DM endpoints ({@code POST /api/dm/conversations/{id}/messages}) continue to work.
 * Messages sent via REST are persisted but NOT broadcast via STOMP; the frontend should use
 * STOMP for live conversations and REST only for history loading.
 */
@Controller
public class StompDirectMessageController {

    private static final Logger log = LoggerFactory.getLogger(StompDirectMessageController.class);

    private final DirectConversationService directConversationService;
    private final DirectConversationMembershipRepository membershipRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public StompDirectMessageController(DirectConversationService directConversationService,
                                        DirectConversationMembershipRepository membershipRepository,
                                        UserRepository userRepository,
                                        SimpMessagingTemplate messagingTemplate) {
        this.directConversationService = directConversationService;
        this.membershipRepository = membershipRepository;
        this.userRepository = userRepository;
        this.messagingTemplate = messagingTemplate;
    }

    /**
     * Handles a STOMP SEND to {@code /app/dm/conversations/{conversationId}/messages}.
     *
     * <p>Steps:
     * <ol>
     *   <li>Validate the authenticated principal.</li>
     *   <li>Validate content via JSR-303.</li>
     *   <li>Delegate to {@link DirectConversationService#sendMessage} for authorization and
     *       persistence (verifies the sender is a conversation member).</li>
     *   <li>Resolve all conversation participants from the database.</li>
     *   <li>Deliver the saved DTO to each participant's user-specific queue.
     *       This ensures ONLY the two participants receive the event — no global broadcast.</li>
     * </ol>
     *
     * @param conversationId  conversation path variable
     * @param payload         client-supplied message body (content only)
     * @param principal       server-side authenticated principal
     */
    @MessageMapping("/dm/conversations/{conversationId}/messages")
    public void sendDirectMessage(
            @DestinationVariable Long conversationId,
            @Valid @Payload StompSendMessagePayload payload,
            Principal principal) {

        if (principal == null) {
            throw new StompAuthException("Unauthenticated SEND to DM destination");
        }

        String email = principal.getName();
        User sender = userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("Sender not found: " + email));

        // Build the same request object used by the REST API.
        SendDirectMessageRequest request = new SendDirectMessageRequest();
        request.setContent(payload.getContent());
        request.setAttachmentUrl(payload.getAttachmentUrl());
        request.setAttachmentName(payload.getAttachmentName());
        request.setAttachmentType(payload.getAttachmentType());
        request.setAttachmentSize(payload.getAttachmentSize());

        // Persist via existing service (validates conversation membership).
        // Transaction commits before delivery below.
        DirectMessageDto saved = directConversationService.sendMessage(conversationId, request, sender);

        // Resolve all members of the conversation to deliver to each participant privately.
        // Never broadcast to a global topic — DMs are strictly point-to-point.
        List<String> participantEmails = membershipRepository
                .findByConversationIdWithUser(conversationId)
                .stream()
                .map(m -> m.getUser().getEmail())
                .toList();

        String userQueueDestination = "/queue/dm/" + conversationId;
        for (String participantEmail : participantEmails) {
            messagingTemplate.convertAndSendToUser(participantEmail, userQueueDestination, saved);
        }

        log.debug("DM delivered: sender={} conversationId={} msgId={} participants={}",
                email, conversationId, saved.getId(), participantEmails);
    }

    /**
     * Handles a STOMP SEND to {@code /app/dm/conversations/{conversationId}/typing}.
     *
     * <p>Steps:
     * <ol>
     *   <li>Validate authenticated principal.</li>
     *   <li>Validate conversation membership (caller must be a participant).</li>
     *   <li>Deliver typing event ONLY to the other participant(s) via private user queue.</li>
     * </ol>
     * State is transient and never persisted.
     */
    @MessageMapping("/dm/conversations/{conversationId}/typing")
    public void sendDirectTyping(
            @DestinationVariable Long conversationId,
            @Valid @Payload com.talksy.dto.TypingRequest payload,
            Principal principal) {

        if (principal == null) {
            throw new StompAuthException("Unauthenticated SEND to DM typing destination");
        }

        String email = principal.getName();
        User sender = userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("Sender not found: " + email));

        if (!membershipRepository.existsByConversationIdAndUserId(conversationId, sender.getId())) {
            throw new AccessDeniedException("You are not a participant of conversation " + conversationId);
        }

        com.talksy.dto.DirectTypingEvent event = new com.talksy.dto.DirectTypingEvent(
                conversationId,
                sender.getId(),
                sender.getFullName(),
                sender.getDisplayName(),
                Boolean.TRUE.equals(payload.getTyping()),
                java.time.Instant.now()
        );

        List<com.talksy.entity.DirectConversationMembership> memberships =
                membershipRepository.findByConversationIdWithUser(conversationId);

        String userQueueDestination = "/queue/dm/" + conversationId + "/typing";
        for (com.talksy.entity.DirectConversationMembership m : memberships) {
            if (!m.getUser().getId().equals(sender.getId())) {
                messagingTemplate.convertAndSendToUser(m.getUser().getEmail(), userQueueDestination, event);
            }
        }

        log.debug("DM typing event delivered: sender={} conversationId={} typing={}",
                email, conversationId, payload.getTyping());
    }
}

package com.talksy.websocket;

import com.talksy.dto.DirectMessageDto;
import com.talksy.dto.SendDirectMessageRequest;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.DirectConversationMembership;
import com.talksy.entity.User;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.UserRepository;
import com.talksy.service.DirectConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link StompDirectMessageController}.
 *
 * Verifies:
 * <ol>
 *   <li>A conversation member can send a direct message.</li>
 *   <li>The message is persisted before delivery.</li>
 *   <li>The message is delivered to ALL conversation participants, including the sender.</li>
 *   <li>The message is NOT sent to any global topic.</li>
 *   <li>A non-member is rejected by the service layer — no delivery happens.</li>
 *   <li>A null principal is rejected.</li>
 *   <li>An unknown sender email is rejected.</li>
 *   <li>Sender identity comes from the principal, not from any payload field.</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class StompDirectMessageControllerTest {

    @Mock
    private DirectConversationService directConversationService;

    @Mock
    private DirectConversationMembershipRepository membershipRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private StompDirectMessageController controller;

    private User alice;
    private User bob;
    private Principal alicePrincipal;

    @BeforeEach
    void setUp() {
        alice = new User();
        alice.setId(1L);
        alice.setEmail("alice@talksy.local");
        alice.setFullName("Alice");

        bob = new User();
        bob.setId(2L);
        bob.setEmail("bob@talksy.local");
        bob.setFullName("Bob");

        alicePrincipal = new UsernamePasswordAuthenticationToken("alice@talksy.local", null);
    }

    @Test
    void sendDirectMessage_validSender_persistsAndDeliverstoBothParticipants() {
        DirectMessageDto saved = new DirectMessageDto();
        saved.setId(10L);
        saved.setConversationId(55L);
        saved.setSender(new UserSummaryDto(1L, "alice@talksy.local", "Alice", null, "AL", "#3b82f6"));
        saved.setContent("Hello Bob!");
        saved.setIsRead(false);
        saved.setCreatedAt(Instant.now());

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(directConversationService.sendMessage(eq(55L), any(SendDirectMessageRequest.class), eq(alice)))
                .thenReturn(saved);

        // Simulate the two conversation participants
        DirectConversationMembership m1 = new DirectConversationMembership();
        m1.setUser(alice);
        DirectConversationMembership m2 = new DirectConversationMembership();
        m2.setUser(bob);
        when(membershipRepository.findByConversationIdWithUser(55L)).thenReturn(List.of(m1, m2));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello Bob!");

        assertDoesNotThrow(() -> controller.sendDirectMessage(55L, payload, alicePrincipal));

        // Service called exactly once (persistence)
        verify(directConversationService, times(1))
                .sendMessage(eq(55L), any(SendDirectMessageRequest.class), eq(alice));

        // Delivered to both participants
        verify(messagingTemplate).convertAndSendToUser(
                eq("alice@talksy.local"), eq("/queue/dm/55"), eq(saved));
        verify(messagingTemplate).convertAndSendToUser(
                eq("bob@talksy.local"), eq("/queue/dm/55"), eq(saved));

        // NOT sent to any other destination
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendDirectMessage_persistenceFails_noDelivery() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(directConversationService.sendMessage(anyLong(), any(), any()))
                .thenThrow(new AccessDeniedException("Not a member of conversation 55"));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Should not be delivered");

        assertThrows(AccessDeniedException.class,
                () -> controller.sendDirectMessage(55L, payload, alicePrincipal));

        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendDirectMessage_nullPrincipal_rejected() {
        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello!");

        assertThrows(StompAuthException.class,
                () -> controller.sendDirectMessage(55L, payload, null));

        verify(directConversationService, never()).sendMessage(anyLong(), any(), any());
        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }

    @Test
    void sendDirectMessage_unknownEmail_rejected() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.empty());

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello!");

        assertThrows(AccessDeniedException.class,
                () -> controller.sendDirectMessage(55L, payload, alicePrincipal));

        verify(directConversationService, never()).sendMessage(anyLong(), any(), any());
    }

    @Test
    void sendDirectMessage_noGlobalBroadcast() {
        DirectMessageDto saved = new DirectMessageDto();
        saved.setId(11L);
        saved.setConversationId(55L);
        saved.setContent("Private!");

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(directConversationService.sendMessage(anyLong(), any(), eq(alice))).thenReturn(saved);

        DirectConversationMembership m1 = new DirectConversationMembership();
        m1.setUser(alice);
        when(membershipRepository.findByConversationIdWithUser(55L)).thenReturn(List.of(m1));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Private!");

        controller.sendDirectMessage(55L, payload, alicePrincipal);

        // convertAndSend (global) must NEVER be called for DMs
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
        // Only convertAndSendToUser allowed
        verify(messagingTemplate, atLeastOnce())
                .convertAndSendToUser(anyString(), anyString(), any());
    }

    @Test
    void sendDirectMessage_senderDerivedFromPrincipal_notFromPayload() {
        DirectMessageDto saved = new DirectMessageDto();
        saved.setId(12L);
        saved.setContent("From principal");

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(directConversationService.sendMessage(eq(55L), any(), eq(alice))).thenReturn(saved);

        DirectConversationMembership m1 = new DirectConversationMembership();
        m1.setUser(alice);
        when(membershipRepository.findByConversationIdWithUser(55L)).thenReturn(List.of(m1));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("From principal");

        controller.sendDirectMessage(55L, payload, alicePrincipal);

        ArgumentCaptor<User> senderCaptor = ArgumentCaptor.forClass(User.class);
        verify(directConversationService).sendMessage(anyLong(), any(), senderCaptor.capture());
        assertEquals(alice.getEmail(), senderCaptor.getValue().getEmail(),
                "Sender must be resolved from principal, not payload");
    }

    @Test
    void sendDirectTyping_validParticipant_deliversOnlyToOtherParticipant() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(membershipRepository.existsByConversationIdAndUserId(55L, 1L)).thenReturn(true);

        DirectConversationMembership m1 = new DirectConversationMembership();
        m1.setUser(alice);
        DirectConversationMembership m2 = new DirectConversationMembership();
        m2.setUser(bob);
        when(membershipRepository.findByConversationIdWithUser(55L)).thenReturn(List.of(m1, m2));

        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertDoesNotThrow(() -> controller.sendDirectTyping(55L, req, alicePrincipal));

        // Must deliver to Bob only, NOT to Alice herself
        verify(messagingTemplate, times(1)).convertAndSendToUser(
                eq("bob@talksy.local"),
                eq("/queue/dm/55/typing"),
                any(com.talksy.dto.DirectTypingEvent.class));
        verify(messagingTemplate, never()).convertAndSendToUser(
                eq("alice@talksy.local"),
                anyString(),
                any());
        // Must never broadcast globally
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendDirectTyping_nonParticipant_throwsAccessDenied() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(alice));
        when(membershipRepository.existsByConversationIdAndUserId(55L, 1L)).thenReturn(false);

        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertThrows(AccessDeniedException.class, () -> controller.sendDirectTyping(55L, req, alicePrincipal));

        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }

    @Test
    void sendDirectTyping_nullPrincipal_throwsStompAuthException() {
        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertThrows(StompAuthException.class, () -> controller.sendDirectTyping(55L, req, null));
    }
}

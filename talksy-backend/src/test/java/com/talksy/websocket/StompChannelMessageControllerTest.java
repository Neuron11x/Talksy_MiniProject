package com.talksy.websocket;

import com.talksy.dto.ChannelMessageDto;
import com.talksy.dto.SendChannelMessageRequest;
import com.talksy.entity.User;
import com.talksy.repository.UserRepository;
import com.talksy.service.ChannelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.security.Principal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link StompChannelMessageController}.
 *
 * Uses Mockito to isolate the controller from the database and messaging broker.
 * These tests verify:
 * <ol>
 *   <li>An authorised sender can send a channel message.</li>
 *   <li>The saved DTO is broadcast to the correct broker destination.</li>
 *   <li>Persistence happens before broadcast — if persistence fails, no event is sent.</li>
 *   <li>An unknown email (invalid principal) is rejected.</li>
 *   <li>A null principal is rejected.</li>
 *   <li>A non-member attempting to send is rejected by the service layer.</li>
 *   <li>Sender identity cannot be overridden by payload content.</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class StompChannelMessageControllerTest {

    @Mock
    private ChannelService channelService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private StompChannelMessageController controller;

    private User mockUser;
    private Principal principal;

    @BeforeEach
    void setUp() {
        mockUser = new User();
        mockUser.setId(1L);
        mockUser.setEmail("alice@talksy.local");
        mockUser.setFullName("Alice");
        principal = new UsernamePasswordAuthenticationToken("alice@talksy.local", null);
    }

    @Test
    void sendChannelMessage_validSender_persistsAndBroadcasts() {
        ChannelMessageDto saved = new ChannelMessageDto();
        saved.setId(42L);
        saved.setChannelId(5L);
        saved.setContent("Hello!");
        saved.setCreatedAt(Instant.now());

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.sendMessage(eq(10L), eq(5L), any(SendChannelMessageRequest.class), eq(mockUser)))
                .thenReturn(saved);

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello!");

        assertDoesNotThrow(() -> controller.sendChannelMessage(10L, 5L, payload, principal));

        // Verify message was persisted
        verify(channelService, times(1)).sendMessage(eq(10L), eq(5L), any(), eq(mockUser));

        // Verify broadcast to correct destination
        verify(messagingTemplate, times(1)).convertAndSend(
                eq("/topic/workspaces/10/channels/5/messages"),
                eq(saved));
    }

    @Test
    void sendChannelMessage_persistenceFails_noBroadcast() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.sendMessage(anyLong(), anyLong(), any(), any()))
                .thenThrow(new AccessDeniedException("Not a channel member"));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Should not be broadcast");

        assertThrows(AccessDeniedException.class,
                () -> controller.sendChannelMessage(10L, 5L, payload, principal));

        // Must NOT broadcast if persistence threw
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendChannelMessage_nullPrincipal_rejected() {
        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello!");

        assertThrows(StompAuthException.class,
                () -> controller.sendChannelMessage(10L, 5L, payload, null));

        verify(channelService, never()).sendMessage(anyLong(), anyLong(), any(), any());
        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendChannelMessage_unknownEmail_rejected() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.empty());

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Hello!");

        assertThrows(AccessDeniedException.class,
                () -> controller.sendChannelMessage(10L, 5L, payload, principal));

        verify(channelService, never()).sendMessage(anyLong(), anyLong(), any(), any());
    }

    @Test
    void sendChannelMessage_nonMember_rejectedByService() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.sendMessage(anyLong(), anyLong(), any(), any()))
                .thenThrow(new AccessDeniedException("You are not a member of workspace id 10"));

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("I shouldn't be here");

        assertThrows(AccessDeniedException.class,
                () -> controller.sendChannelMessage(10L, 5L, payload, principal));

        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendChannelMessage_senderDerivedFromPrincipal_notFromPayload() {
        // The payload deliberately contains only content — no sender info.
        // The controller must ignore any other field and resolve sender from Principal.
        ChannelMessageDto saved = new ChannelMessageDto();
        saved.setId(7L);
        saved.setContent("Legit message");

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.sendMessage(eq(10L), eq(5L), any(SendChannelMessageRequest.class), eq(mockUser)))
                .thenReturn(saved);

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Legit message");

        controller.sendChannelMessage(10L, 5L, payload, principal);

        // The service was called with the resolved mockUser, not any user from payload
        verify(channelService).sendMessage(eq(10L), eq(5L), any(), eq(mockUser));
    }

    @Test
    void sendChannelMessage_broadcastsToCorrectTopic() {
        ChannelMessageDto saved = new ChannelMessageDto();
        saved.setId(99L);
        saved.setContent("Routing check");

        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.sendMessage(eq(20L), eq(30L), any(), eq(mockUser))).thenReturn(saved);

        StompSendMessagePayload payload = new StompSendMessagePayload();
        payload.setContent("Routing check");

        controller.sendChannelMessage(20L, 30L, payload, principal);

        verify(messagingTemplate).convertAndSend(
                eq("/topic/workspaces/20/channels/30/messages"), eq(saved));

        // Must NOT broadcast to any other destination
        verify(messagingTemplate, never()).convertAndSend(
                eq("/topic/workspaces/10/channels/5/messages"), any(Object.class));
    }

    @Test
    void sendChannelTyping_validMember_broadcastsEvent() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        // channelService.getChannel succeeds (user has access)
        when(channelService.getChannel(eq(10L), eq(5L), eq(mockUser))).thenReturn(null);

        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertDoesNotThrow(() -> controller.sendChannelTyping(10L, 5L, req, principal));

        org.mockito.ArgumentCaptor<com.talksy.dto.ChannelTypingEvent> captor =
                org.mockito.ArgumentCaptor.forClass(com.talksy.dto.ChannelTypingEvent.class);
        verify(messagingTemplate).convertAndSend(
                eq("/topic/workspaces/10/channels/5/typing"), captor.capture());

        com.talksy.dto.ChannelTypingEvent event = captor.getValue();
        assertEquals(10L, event.getWorkspaceId());
        assertEquals(5L, event.getChannelId());
        assertEquals(1L, event.getUserId());
        assertTrue(event.getTyping());
    }

    @Test
    void sendChannelTyping_unauthorized_throwsAccessDeniedAndNoBroadcast() {
        when(userRepository.findByEmail("alice@talksy.local")).thenReturn(Optional.of(mockUser));
        when(channelService.getChannel(eq(10L), eq(5L), eq(mockUser)))
                .thenThrow(new AccessDeniedException("Access denied to private channel"));

        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertThrows(AccessDeniedException.class, () -> controller.sendChannelTyping(10L, 5L, req, principal));

        verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
    }

    @Test
    void sendChannelTyping_nullPrincipal_throwsStompAuthException() {
        com.talksy.dto.TypingRequest req = new com.talksy.dto.TypingRequest(true);
        assertThrows(StompAuthException.class, () -> controller.sendChannelTyping(10L, 5L, req, null));
    }
}

package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.security.*;
import com.talksy.service.DirectConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DirectConversationController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class,
        CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class DirectConversationControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private DirectConversationService directConversationService;
    @MockitoBean private CurrentUserResolver currentUserResolver;

    private User testUser;
    private DirectConversationDto sampleConversation;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("alice@talksy.local");
        testUser.setFullName("Alice");
        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        UserSummaryDto alice = new UserSummaryDto(1L, "alice@talksy.local", "Alice", null, "AL", "#3b82f6");
        UserSummaryDto bob = new UserSummaryDto(2L, "bob@talksy.local", "Bob", null, "BO", "#10b981");

        sampleConversation = new DirectConversationDto();
        sampleConversation.setId(100L);
        sampleConversation.setWorkspaceId(1L);
        sampleConversation.setParticipants(List.of(alice, bob));
        sampleConversation.setCreatedAt(Instant.now());
        sampleConversation.setUnreadCount(0);
    }

    // ----- List conversations -----

    @Test
    void listConversationsReturns200ForAuthenticatedUser() throws Exception {
        when(directConversationService.listConversations(testUser)).thenReturn(List.of(sampleConversation));

        mockMvc.perform(get("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(100));
    }

    @Test
    void listConversationsReturns401ForUnauthenticatedUser() throws Exception {
        mockMvc.perform(get("/api/dm/conversations"))
                .andExpect(status().isUnauthorized());
    }

    // ----- Create / get existing conversation -----

    @Test
    void createConversationReturns201ForNewConversation() throws Exception {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(2L);

        when(directConversationService.getOrCreateConversation(any(), eq(testUser)))
                .thenReturn(new DirectConversationService.ConversationResult(sampleConversation, true));

        mockMvc.perform(post("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    void createConversationReturns200WhenAlreadyExists() throws Exception {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(2L);

        when(directConversationService.getOrCreateConversation(any(), eq(testUser)))
                .thenReturn(new DirectConversationService.ConversationResult(sampleConversation, false));

        mockMvc.perform(post("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    void createConversationReturns400WhenParticipantIdMissing() throws Exception {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        // participantId not set

        mockMvc.perform(post("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.participantId").isNotEmpty());
    }

    @Test
    void createConversationReturns400WhenUserAddsSelf() throws Exception {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(1L);

        when(directConversationService.getOrCreateConversation(any(), eq(testUser)))
                .thenThrow(new IllegalArgumentException("You cannot start a conversation with yourself"));

        mockMvc.perform(post("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You cannot start a conversation with yourself"));
    }

    @Test
    void createConversationReturns403WhenNoSharedWorkspace() throws Exception {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(99L);

        when(directConversationService.getOrCreateConversation(any(), eq(testUser)))
                .thenThrow(new AccessDeniedException("You do not share a workspace with user 99"));

        mockMvc.perform(post("/api/dm/conversations")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    // ----- Get conversation -----

    @Test
    void getConversationReturns200ForMember() throws Exception {
        when(directConversationService.getConversation(eq(100L), eq(testUser))).thenReturn(sampleConversation);

        mockMvc.perform(get("/api/dm/conversations/100")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    void getConversationReturns403ForNonMember() throws Exception {
        when(directConversationService.getConversation(eq(100L), eq(testUser)))
                .thenThrow(new AccessDeniedException("You are not a member of this conversation"));

        mockMvc.perform(get("/api/dm/conversations/100")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void getConversationReturns404ForUnknownConversation() throws Exception {
        when(directConversationService.getConversation(eq(999L), eq(testUser)))
                .thenThrow(new ResourceNotFoundException("DirectConversation", "id", 999L));

        mockMvc.perform(get("/api/dm/conversations/999")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isNotFound());
    }

    // ----- Messages -----

    @Test
    void listMessagesReturns200ForConversationMember() throws Exception {
        DirectMessageDto msg = new DirectMessageDto();
        msg.setId(1L);
        msg.setConversationId(100L);
        msg.setContent("Hi Bob!");
        msg.setIsRead(false);
        msg.setCreatedAt(Instant.now());

        when(directConversationService.listMessages(eq(100L), eq(0), eq(50), eq(testUser)))
                .thenReturn(List.of(msg));

        mockMvc.perform(get("/api/dm/conversations/100/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].content").value("Hi Bob!"));
    }

    @Test
    void sendMessageReturns201WhenSuccessful() throws Exception {
        SendDirectMessageRequest req = new SendDirectMessageRequest();
        req.setContent("Hello Bob!");

        DirectMessageDto saved = new DirectMessageDto();
        saved.setId(10L);
        saved.setConversationId(100L);
        saved.setContent("Hello Bob!");
        saved.setIsRead(false);
        saved.setCreatedAt(Instant.now());

        when(directConversationService.sendMessage(eq(100L), any(), eq(testUser))).thenReturn(saved);

        mockMvc.perform(post("/api/dm/conversations/100/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.content").value("Hello Bob!"))
                .andExpect(jsonPath("$.isRead").value(false));
    }

    @Test
    void sendMessageReturns400WhenContentIsBlank() throws Exception {
        SendDirectMessageRequest req = new SendDirectMessageRequest();
        req.setContent("");

        mockMvc.perform(post("/api/dm/conversations/100/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendMessageReturns403ForNonMember() throws Exception {
        SendDirectMessageRequest req = new SendDirectMessageRequest();
        req.setContent("Hi!");

        when(directConversationService.sendMessage(eq(100L), any(), eq(testUser)))
                .thenThrow(new AccessDeniedException("You are not a member of this conversation"));

        mockMvc.perform(post("/api/dm/conversations/100/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    // ----- Read receipts -----

    @Test
    void markAsReadReturns200WhenRecipientMarksMessage() throws Exception {
        DirectMessageDto updated = new DirectMessageDto();
        updated.setId(1L);
        updated.setConversationId(100L);
        updated.setContent("Hi!");
        updated.setIsRead(true);
        updated.setCreatedAt(Instant.now());

        when(directConversationService.markAsRead(eq(100L), eq(1L), eq(testUser))).thenReturn(updated);

        mockMvc.perform(patch("/api/dm/conversations/100/messages/1/read")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isRead").value(true));
    }

    @Test
    void markAsReadReturns403WhenSenderTriesToMarkOwnMessage() throws Exception {
        when(directConversationService.markAsRead(eq(100L), eq(1L), eq(testUser)))
                .thenThrow(new AccessDeniedException("You cannot mark your own message as read"));

        mockMvc.perform(patch("/api/dm/conversations/100/messages/1/read")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isForbidden());
    }
}

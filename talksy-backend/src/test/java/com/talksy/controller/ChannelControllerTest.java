package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.security.*;
import com.talksy.service.ChannelService;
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

@WebMvcTest(ChannelController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class,
        CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class ChannelControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private ChannelService channelService;
    @MockitoBean private CurrentUserResolver currentUserResolver;

    private User testUser;
    private ChannelDto sampleChannel;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("alice@talksy.local");
        testUser.setFullName("Alice");
        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        UserSummaryDto creator = new UserSummaryDto(1L, "alice@talksy.local", "Alice", null, "AL", "#3b82f6");
        sampleChannel = new ChannelDto();
        sampleChannel.setId(10L);
        sampleChannel.setWorkspaceId(1L);
        sampleChannel.setName("general");
        sampleChannel.setTopic("General discussion");
        sampleChannel.setIsPrivate(false);
        sampleChannel.setCreatedBy(creator);
        sampleChannel.setCreatedAt(Instant.now());
        sampleChannel.setUpdatedAt(Instant.now());
    }

    // ----- List channels -----

    @Test
    void listChannelsReturns200ForAuthenticatedMember() throws Exception {
        when(channelService.listChannels(eq(1L), eq(testUser))).thenReturn(List.of(sampleChannel));

        mockMvc.perform(get("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].name").value("general"));
    }

    @Test
    void listChannelsReturns401ForUnauthenticatedRequest() throws Exception {
        mockMvc.perform(get("/api/workspaces/1/channels"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listChannelsReturns403WhenNotWorkspaceMember() throws Exception {
        when(channelService.listChannels(eq(1L), eq(testUser)))
                .thenThrow(new AccessDeniedException("Not a workspace member"));

        mockMvc.perform(get("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isForbidden());
    }

    // ----- Create channel -----

    @Test
    void createChannelReturns201WithValidRequest() throws Exception {
        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("engineering");
        req.setTopic("Eng discussions");
        req.setIsPrivate(false);

        when(channelService.createChannel(eq(1L), any(CreateChannelRequest.class), eq(testUser)))
                .thenReturn(sampleChannel);

        mockMvc.perform(post("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.name").value("general"));
    }

    @Test
    void createChannelReturns400WhenNameIsBlank() throws Exception {
        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("   ");

        mockMvc.perform(post("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").isNotEmpty());
    }

    @Test
    void createChannelReturns403ForNonAdminMember() throws Exception {
        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("test");

        when(channelService.createChannel(eq(1L), any(), eq(testUser)))
                .thenThrow(new AccessDeniedException("Only workspace owners and admins can create channels"));

        mockMvc.perform(post("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    @Test
    void createChannelReturns400ForDuplicateName() throws Exception {
        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("general");

        when(channelService.createChannel(eq(1L), any(), eq(testUser)))
                .thenThrow(new IllegalArgumentException("A channel named 'general' already exists in this workspace"));

        mockMvc.perform(post("/api/workspaces/1/channels")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A channel named 'general' already exists in this workspace"));
    }

    // ----- Get channel -----

    @Test
    void getChannelReturns200ForMember() throws Exception {
        when(channelService.getChannel(eq(1L), eq(10L), eq(testUser))).thenReturn(sampleChannel);

        mockMvc.perform(get("/api/workspaces/1/channels/10")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10));
    }

    @Test
    void getChannelReturns403ForPrivateChannelNonMember() throws Exception {
        when(channelService.getChannel(eq(1L), eq(10L), eq(testUser)))
                .thenThrow(new AccessDeniedException("You do not have access to this private channel"));

        mockMvc.perform(get("/api/workspaces/1/channels/10")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void getChannelReturns404WhenChannelNotInWorkspace() throws Exception {
        when(channelService.getChannel(eq(1L), eq(99L), eq(testUser)))
                .thenThrow(new ResourceNotFoundException("Channel", "id", 99L));

        mockMvc.perform(get("/api/workspaces/1/channels/99")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isNotFound());
    }

    // ----- Membership -----

    @Test
    void addMemberReturns201WhenSuccessful() throws Exception {
        AddChannelMemberRequest req = new AddChannelMemberRequest();
        req.setUserId(2L);

        doNothing().when(channelService).addMember(eq(1L), eq(10L), any(), eq(testUser));

        mockMvc.perform(post("/api/workspaces/1/channels/10/members")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());
    }

    @Test
    void removeMemberReturns204WhenSuccessful() throws Exception {
        doNothing().when(channelService).removeMember(eq(1L), eq(10L), eq(2L), eq(testUser));

        mockMvc.perform(delete("/api/workspaces/1/channels/10/members/2")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isNoContent());
    }

    // ----- Messages -----

    @Test
    void listMessagesReturns200WithMessages() throws Exception {
        ChannelMessageDto msg = new ChannelMessageDto();
        msg.setId(1L);
        msg.setChannelId(10L);
        msg.setContent("Hello world");
        msg.setCreatedAt(Instant.now());

        when(channelService.listMessages(eq(1L), eq(10L), eq(0), eq(50), eq(testUser)))
                .thenReturn(List.of(msg));

        mockMvc.perform(get("/api/workspaces/1/channels/10/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].content").value("Hello world"));
    }

    @Test
    void sendMessageReturns201WhenSuccessful() throws Exception {
        SendChannelMessageRequest req = new SendChannelMessageRequest();
        req.setContent("Hello!");

        ChannelMessageDto saved = new ChannelMessageDto();
        saved.setId(5L);
        saved.setChannelId(10L);
        saved.setContent("Hello!");
        saved.setCreatedAt(Instant.now());

        when(channelService.sendMessage(eq(1L), eq(10L), any(), eq(testUser))).thenReturn(saved);

        mockMvc.perform(post("/api/workspaces/1/channels/10/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.content").value("Hello!"));
    }

    @Test
    void sendMessageReturns400WhenContentIsBlank() throws Exception {
        SendChannelMessageRequest req = new SendChannelMessageRequest();
        req.setContent("   ");

        mockMvc.perform(post("/api/workspaces/1/channels/10/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listMessagesReturns403ForUnauthorizedChannel() throws Exception {
        when(channelService.listMessages(eq(1L), eq(10L), anyInt(), anyInt(), eq(testUser)))
                .thenThrow(new AccessDeniedException("You do not have access to this private channel"));

        mockMvc.perform(get("/api/workspaces/1/channels/10/messages")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alice@talksy.local"))))
                .andExpect(status().isForbidden());
    }
}

package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.AddParticipantRequest;
import com.talksy.dto.CreateMeetingRequest;
import com.talksy.dto.MeetingDto;
import com.talksy.dto.MeetingParticipantDto;
import com.talksy.dto.UpdateMeetingRequest;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.MeetingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(MeetingController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class MeetingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MeetingService meetingService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    private User testUser;
    private MeetingDto sampleMeeting;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("host@talksy.local");
        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        sampleMeeting = new MeetingDto();
        sampleMeeting.setId(10L);
        sampleMeeting.setWorkspaceId(100L);
        sampleMeeting.setTitle("Weekly Sync");
        sampleMeeting.setStatus("SCHEDULED");
        sampleMeeting.setScheduledStartTime(LocalDateTime.now().plusDays(1));
        sampleMeeting.setScheduledEndTime(LocalDateTime.now().plusDays(1).plusHours(1));
    }

    @Test
    @DisplayName("GET /api/workspaces/{workspaceId}/meetings returns list of meetings")
    void testListMeetings() throws Exception {
        when(meetingService.getMeetings(eq(100L), any(), any(), eq(testUser)))
                .thenReturn(List.of(sampleMeeting));

        mockMvc.perform(get("/api/workspaces/100/meetings")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].title").value("Weekly Sync"));
    }

    @Test
    @DisplayName("POST /api/workspaces/{workspaceId}/meetings creates meeting")
    void testCreateMeeting() throws Exception {
        CreateMeetingRequest req = new CreateMeetingRequest();
        req.setTitle("Product Review");
        req.setScheduledStartTime(LocalDateTime.now().plusDays(1));
        req.setScheduledEndTime(LocalDateTime.now().plusDays(1).plusHours(1));

        when(meetingService.createMeeting(eq(100L), any(CreateMeetingRequest.class), eq(testUser)))
                .thenReturn(sampleMeeting);

        mockMvc.perform(post("/api/workspaces/100/meetings")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10));
    }

    @Test
    @DisplayName("PATCH /api/workspaces/{workspaceId}/meetings/{id} updates meeting")
    void testUpdateMeeting() throws Exception {
        UpdateMeetingRequest req = new UpdateMeetingRequest();
        req.setTitle("Updated Title");

        sampleMeeting.setTitle("Updated Title");
        when(meetingService.updateMeeting(eq(100L), eq(10L), any(UpdateMeetingRequest.class), eq(testUser)))
                .thenReturn(sampleMeeting);

        mockMvc.perform(patch("/api/workspaces/100/meetings/10")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated Title"));
    }

    @Test
    @DisplayName("DELETE /api/workspaces/{workspaceId}/meetings/{id} cancels meeting")
    void testCancelMeeting() throws Exception {
        sampleMeeting.setStatus("CANCELLED");
        when(meetingService.cancelMeeting(eq(100L), eq(10L), eq(testUser)))
                .thenReturn(sampleMeeting);

        mockMvc.perform(delete("/api/workspaces/100/meetings/10")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    @DisplayName("POST /api/workspaces/{workspaceId}/meetings/{id}/participants adds participant")
    void testAddParticipant() throws Exception {
        AddParticipantRequest req = new AddParticipantRequest(2L, "ATTENDEE");

        MeetingParticipantDto pDto = new MeetingParticipantDto();
        pDto.setId(100L);
        pDto.setRole("ATTENDEE");

        when(meetingService.addParticipant(eq(100L), eq(10L), any(AddParticipantRequest.class), eq(testUser)))
                .thenReturn(pDto);

        mockMvc.perform(post("/api/workspaces/100/meetings/10/participants")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100));
    }
}


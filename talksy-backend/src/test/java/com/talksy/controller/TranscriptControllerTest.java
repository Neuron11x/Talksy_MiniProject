package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ConversationInsightDto;
import com.talksy.dto.IngestTranscriptTextRequest;
import com.talksy.dto.TranscriptDto;
import com.talksy.dto.TranscriptSegmentDto;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.intelligence.GroqConversationInsightService;
import com.talksy.service.intelligence.TranscriptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TranscriptController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class TranscriptControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private TranscriptService transcriptService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    @MockitoBean
    private GroqConversationInsightService groqConversationInsightService;

    private User testUser;
    private TranscriptDto sampleTranscript;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("host@talksy.local");
        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        sampleTranscript = new TranscriptDto();
        sampleTranscript.setId(100L);
        sampleTranscript.setMeetingId(10L);
        sampleTranscript.setSourceType("PASTED_TEXT");
        sampleTranscript.setProcessingStatus("PROCESSED");
        sampleTranscript.setSegmentCount(2);
    }

    @Test
    @DisplayName("POST /transcript/text ingests pasted text")
    void testIngestText() throws Exception {
        IngestTranscriptTextRequest req = new IngestTranscriptTextRequest("Alice: Welcome everyone.");

        when(transcriptService.ingestPastedText(eq(100L), eq(10L), any(), any(), eq(testUser)))
                .thenReturn(sampleTranscript);

        mockMvc.perform(post("/api/workspaces/100/meetings/10/transcript/text")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.processingStatus").value("PROCESSED"));
    }

    @Test
    @DisplayName("POST /transcript/file ingests multipart file")
    void testIngestFile() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "meeting.vtt",
                "text/vtt",
                "WEBVTT\n\n00:00:00.000 --> 00:00:05.000\nHello".getBytes(StandardCharsets.UTF_8)
        );

        sampleTranscript.setSourceType("VTT");
        when(transcriptService.ingestUploadedFile(eq(100L), eq(10L), any(), eq(testUser)))
                .thenReturn(sampleTranscript);

        mockMvc.perform(multipart("/api/workspaces/100/meetings/10/transcript/file")
                        .file(file)
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sourceType").value("VTT"));
    }

    @Test
    @DisplayName("GET /transcript returns meeting transcript")
    void testGetTranscript() throws Exception {
        when(transcriptService.getMeetingTranscript(eq(100L), eq(10L), eq(testUser)))
                .thenReturn(sampleTranscript);

        mockMvc.perform(get("/api/workspaces/100/meetings/10/transcript")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));
    }

    @Test
    @DisplayName("GET /transcript/segments returns segments")
    void testGetSegments() throws Exception {
        TranscriptSegmentDto seg = new TranscriptSegmentDto();
        seg.setId(1L);
        seg.setSequenceOrder(1);
        seg.setContent("Welcome");

        when(transcriptService.getTranscriptSegments(eq(100L), eq(10L), eq(testUser)))
                .thenReturn(List.of(seg));

        mockMvc.perform(get("/api/workspaces/100/meetings/10/transcript/segments")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("Welcome"));
    }

    @Test
    @DisplayName("GET /insights returns meeting insights")
    void testGetInsights() throws Exception {
        ConversationInsightDto insight = new ConversationInsightDto();
        insight.setId(50L);
        insight.setInsightType("TASK");
        insight.setTitle("Deploy server");

        when(transcriptService.getMeetingInsights(eq(100L), eq(10L), eq(testUser)))
                .thenReturn(List.of(insight));

        mockMvc.perform(get("/api/workspaces/100/meetings/10/insights")
                        .with(jwt().jwt(j -> j.subject("host@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].insightType").value("TASK"));
    }
}


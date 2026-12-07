package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ImportMediaUrlRequest;
import com.talksy.dto.MediaDto;
import com.talksy.dto.TranscriptionJobDto;
import com.talksy.dto.UploadMediaResponse;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.MediaTranscriptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(MeetingMediaController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class MeetingMediaControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MediaTranscriptionService mediaTranscriptionService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    private User testUser;
    private MediaDto sampleMedia;
    private TranscriptionJobDto sampleJob;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("organizer@talksy.local");
        testUser.setFullName("Meeting Organizer");

        sampleJob = new TranscriptionJobDto();
        sampleJob.setId(10L);
        sampleJob.setMediaId(100L);
        sampleJob.setStatus("QUEUED");
        sampleJob.setModelName("small");

        sampleMedia = new MediaDto();
        sampleMedia.setId(100L);
        sampleMedia.setWorkspaceId(1L);
        sampleMedia.setMeetingId(2L);
        sampleMedia.setUploadedById(1L);
        sampleMedia.setUploadedByName("Meeting Organizer");
        sampleMedia.setOriginalFilename("standup.mp3");
        sampleMedia.setMediaType("AUDIO");
        sampleMedia.setContentType("audio/mpeg");
        sampleMedia.setFileSize(1024L);
        sampleMedia.setChecksumSha256("abc123sha256");
        sampleMedia.setCreatedAt(Instant.now());
        sampleMedia.setLatestJob(sampleJob);

        when(currentUserResolver.resolve(any())).thenReturn(testUser);
    }

    @Test
    @DisplayName("POST /media should upload audio file and return 201 Created with job")
    void testUploadMedia() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "standup.mp3", "audio/mpeg", "audio data".getBytes()
        );

        UploadMediaResponse uploadResponse = new UploadMediaResponse(sampleMedia, sampleJob);
        when(mediaTranscriptionService.uploadMedia(eq(1L), eq(2L), any(), eq(testUser)))
                .thenReturn(uploadResponse);

        mockMvc.perform(multipart("/api/workspaces/1/meetings/2/media")
                        .file(file)
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.media.id").value(100))
                .andExpect(jsonPath("$.media.originalFilename").value("standup.mp3"))
                .andExpect(jsonPath("$.job.status").value("QUEUED"));
    }

    @Test
    @DisplayName("GET /media should return list of media items")
    void testListMedia() throws Exception {
        when(mediaTranscriptionService.getMeetingMediaList(eq(1L), eq(2L), eq(testUser)))
                .thenReturn(List.of(sampleMedia));

        mockMvc.perform(get("/api/workspaces/1/meetings/2/media")
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(100))
                .andExpect(jsonPath("$[0].mediaType").value("AUDIO"));
    }

    @Test
    @DisplayName("GET /media/{mediaId} should return single media item")
    void testGetMedia() throws Exception {
        when(mediaTranscriptionService.getMeetingMedia(eq(1L), eq(2L), eq(100L), eq(testUser)))
                .thenReturn(sampleMedia);

        mockMvc.perform(get("/api/workspaces/1/meetings/2/media/100")
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.originalFilename").value("standup.mp3"));
    }

    @Test
    @DisplayName("POST /media/{mediaId}/retry should retry failed job")
    void testRetryJob() throws Exception {
        sampleJob.setStatus("QUEUED");
        sampleJob.setAttemptCount(2);

        when(mediaTranscriptionService.retryJob(eq(1L), eq(2L), eq(100L), eq(testUser)))
                .thenReturn(sampleJob);

        mockMvc.perform(post("/api/workspaces/1/meetings/2/media/100/retry")
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.attemptCount").value(2))
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    @DisplayName("POST /media/from-url should validate URL, queue job, and return 201 Created")
    void testImportMediaFromUrl() throws Exception {
        MediaDto urlMedia = new MediaDto();
        urlMedia.setId(201L);
        urlMedia.setWorkspaceId(1L);
        urlMedia.setMeetingId(2L);
        urlMedia.setOriginalFilename("demo.mp4");
        urlMedia.setMediaType("VIDEO");
        urlMedia.setSourceOrigin("URL_IMPORT");
        urlMedia.setSourceUrl("https://cdn.example.com/demo.mp4");
        urlMedia.setSourceProvider("DIRECT_HTTPS");

        TranscriptionJobDto urlJob = new TranscriptionJobDto();
        urlJob.setId(301L);
        urlJob.setMediaId(201L);
        urlJob.setStatus("QUEUED");

        when(mediaTranscriptionService.importMediaFromUrl(eq(1L), eq(2L), any(ImportMediaUrlRequest.class), eq(testUser)))
                .thenReturn(new UploadMediaResponse(urlMedia, urlJob));

        mockMvc.perform(post("/api/workspaces/1/meetings/2/media/from-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImportMediaUrlRequest("https://cdn.example.com/demo.mp4")))
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.media.id").value(201))
                .andExpect(jsonPath("$.media.sourceOrigin").value("URL_IMPORT"))
                .andExpect(jsonPath("$.media.sourceProvider").value("DIRECT_HTTPS"))
                .andExpect(jsonPath("$.job.status").value("QUEUED"));
    }

    @Test
    @DisplayName("POST /media/from-url should reject blank URL with 400 and unauthorized workspace with 403")
    void testImportMediaFromUrlValidationAndAuth() throws Exception {
        mockMvc.perform(post("/api/workspaces/1/meetings/2/media/from-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImportMediaUrlRequest("   ")))
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isBadRequest());

        when(mediaTranscriptionService.importMediaFromUrl(eq(1L), eq(2L), any(ImportMediaUrlRequest.class), eq(testUser)))
                .thenThrow(new AccessDeniedException("Not a workspace member"));

        mockMvc.perform(post("/api/workspaces/1/meetings/2/media/from-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ImportMediaUrlRequest("https://cdn.example.com/demo.mp4")))
                        .with(jwt().jwt(j -> j.subject("organizer@talksy.local"))))
                .andExpect(status().isForbidden());
    }
}

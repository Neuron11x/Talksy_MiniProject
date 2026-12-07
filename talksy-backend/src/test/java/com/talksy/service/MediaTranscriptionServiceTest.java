package com.talksy.service;

import com.talksy.dto.ImportMediaUrlRequest;
import com.talksy.dto.UploadMediaResponse;
import com.talksy.service.intelligence.TranscriptParserService;
import com.talksy.entity.Meeting;
import com.talksy.entity.MeetingMedia;
import com.talksy.entity.TranscriptionJob;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.repository.MeetingMediaRepository;
import com.talksy.repository.MeetingRepository;
import com.talksy.repository.TranscriptionJobRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.service.intelligence.TranscriptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import org.springframework.security.access.AccessDeniedException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaTranscriptionServiceTest {

    @Mock
    private MeetingMediaRepository mediaRepository;

    @Mock
    private TranscriptionJobRepository jobRepository;

    @Mock
    private MeetingRepository meetingRepository;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private MediaStorageService mediaStorageService;

    @Mock
    private TranscriptionWorkerClient workerClient;

    @Mock
    private TranscriptService transcriptService;

    @Mock
    private RemoteMediaFetchService remoteMediaFetchService;

    private Executor synchronousExecutor = Runnable::run;

    private MediaTranscriptionService service;

    private Workspace workspace;
    private Meeting meeting;
    private User user;

    @BeforeEach
    void setUp() {
        service = new MediaTranscriptionService(
                mediaRepository,
                jobRepository,
                meetingRepository,
                workspaceRepository,
                workspaceMembershipRepository,
                mediaStorageService,
                workerClient,
                transcriptService,
                null,
                null,
                remoteMediaFetchService,
                new TranscriptParserService(),
                synchronousExecutor
        );

        workspace = new Workspace();
        workspace.setId(1L);

        user = new User();
        user.setId(2L);
        user.setFullName("Meeting Host");

        meeting = new Meeting();
        meeting.setId(3L);
        meeting.setWorkspace(workspace);
        meeting.setCreatedBy(user);
    }

    @Test
    @DisplayName("Should successfully upload media and initialize job")
    void testUploadMedia() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 2L)).thenReturn(true);
        when(meetingRepository.findByIdAndWorkspaceId(3L, 1L)).thenReturn(Optional.of(meeting));

        MockMultipartFile file = new MockMultipartFile("file", "call.mp3", "audio/mpeg", "data".getBytes());
        MediaStorageService.StoredMediaInfo info = new MediaStorageService.StoredMediaInfo(
                "call.mp3",
                MeetingMedia.MediaType.AUDIO,
                "audio/mpeg",
                4L,
                "sha256hash",
                "/tmp/call.mp3"
        );
        when(mediaStorageService.storeMediaFile(1L, 3L, file)).thenReturn(info);

        MeetingMedia savedMedia = new MeetingMedia(
                workspace, meeting, user, "call.mp3", MeetingMedia.MediaType.AUDIO,
                "audio/mpeg", 4L, "sha256hash", "/tmp/call.mp3"
        );
        savedMedia.setId(10L);
        when(mediaRepository.save(any(MeetingMedia.class))).thenReturn(savedMedia);

        TranscriptionJob savedJob = new TranscriptionJob(savedMedia);
        savedJob.setId(20L);
        when(jobRepository.save(any(TranscriptionJob.class))).thenReturn(savedJob);
        when(jobRepository.findByIdWithDetails(20L)).thenReturn(Optional.of(savedJob));
        when(mediaStorageService.resolvePath("/tmp/call.mp3")).thenReturn(Path.of("non_existent_fake.mp3"));

        UploadMediaResponse response = service.uploadMedia(1L, 3L, file, user);

        assertThat(response).isNotNull();
        assertThat(response.getMedia().getId()).isEqualTo(10L);
        assertThat(response.getJob().getId()).isEqualTo(20L);
    }

    @Test
    @DisplayName("Should reject retry when job is not FAILED")
    void testRetryNonFailedJob() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 2L)).thenReturn(true);
        when(meetingRepository.findByIdAndWorkspaceId(3L, 1L)).thenReturn(Optional.of(meeting));

        MeetingMedia media = new MeetingMedia();
        media.setId(10L);
        when(mediaRepository.findByIdAndMeetingId(10L, 3L)).thenReturn(Optional.of(media));

        TranscriptionJob activeJob = new TranscriptionJob(media);
        activeJob.setStatus(TranscriptionJob.Status.TRANSCRIBING);
        when(jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(10L)).thenReturn(Optional.of(activeJob));

        assertThatThrownBy(() -> service.retryJob(1L, 3L, 10L, user))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only failed transcription jobs can be retried");
    }

    @Test
    @DisplayName("Should recover interrupted jobs on application startup")
    void testRecoverInterruptedJobs() {
        TranscriptionJob interruptedJob = new TranscriptionJob();
        interruptedJob.setId(99L);
        interruptedJob.setStatus(TranscriptionJob.Status.TRANSCRIBING);

        when(jobRepository.findByStatusIn(anyList())).thenReturn(List.of(interruptedJob));

        service.recoverInterruptedJobs();

        assertThat(interruptedJob.getStatus()).isEqualTo(TranscriptionJob.Status.FAILED);
        assertThat(interruptedJob.getErrorCode()).isEqualTo("SERVER_RESTARTED");
        verify(jobRepository, times(1)).save(interruptedJob);
    }

    @Test
    @DisplayName("Should import media from URL, fetch, transcribe via worker, and complete job")
    void testImportMediaFromUrlSuccess(@org.junit.jupiter.api.io.TempDir Path tempDir) throws Exception {
        Path downloadedFile = tempDir.resolve("standup.mp4");
        Files.writeString(downloadedFile, "fake-video-bytes");

        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 2L)).thenReturn(true);
        when(meetingRepository.findByIdAndWorkspaceId(3L, 1L)).thenReturn(Optional.of(meeting));

        String url = "https://cdn.example.com/recordings/standup.mp4?token=secret123";
        RemoteMediaFetchService.ValidatedSourceUrl validated = new RemoteMediaFetchService.ValidatedSourceUrl(
                url,
                "https://cdn.example.com/recordings/standup.mp4?[REDACTED]",
                "urlsha256abc",
                RemoteMediaFetchService.SourceProvider.DIRECT_HTTPS,
                "standup.mp4",
                MeetingMedia.MediaType.VIDEO,
                InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})
        );
        when(remoteMediaFetchService.validateSourceUrl(url)).thenReturn(validated);
        when(mediaRepository.findByMeetingIdAndSourceUrlSha256OrderByCreatedAtDesc(3L, "urlsha256abc"))
                .thenReturn(List.of());

        when(mediaRepository.save(any(MeetingMedia.class))).thenAnswer(inv -> {
            MeetingMedia m = inv.getArgument(0);
            if (m.getId() == null) m.setId(55L);
            return m;
        });
        when(jobRepository.save(any(TranscriptionJob.class))).thenAnswer(inv -> {
            TranscriptionJob j = inv.getArgument(0);
            if (j.getId() == null) j.setId(77L);
            return j;
        });
        when(jobRepository.findByIdWithDetails(77L)).thenAnswer(inv -> {
            MeetingMedia m = new MeetingMedia(workspace, meeting, user, "standup.mp4",
                    MeetingMedia.MediaType.VIDEO, "application/octet-stream", 0L, "urlsha256abc", "PENDING_REMOTE_FETCH");
            m.setId(55L);
            m.setSourceOrigin(MeetingMedia.SourceOrigin.URL_IMPORT);
            m.setSourceUrl(url);
            m.setSourceUrlSha256("urlsha256abc");
            m.setSourceProvider("DIRECT_HTTPS");
            TranscriptionJob j = new TranscriptionJob(m);
            j.setId(77L);
            return Optional.of(j);
        });

        MediaStorageService.StoredMediaInfo stored = new MediaStorageService.StoredMediaInfo(
                "standup.mp4",
                MeetingMedia.MediaType.VIDEO,
                "video/mp4",
                16L,
                "filesha256",
                downloadedFile.toString()
        );
        when(remoteMediaFetchService.fetchAndStore(1L, 3L, url)).thenReturn(
                new RemoteMediaFetchService.RemoteFetchResult(
                        false,
                        null,
                        null,
                        stored,
                        RemoteMediaFetchService.SourceProvider.DIRECT_HTTPS,
                        "https://cdn.example.com/recordings/standup.mp4?[REDACTED]",
                        "{\"provider\":\"DIRECT_HTTPS\"}"
                )
        );
        when(mediaStorageService.resolvePath(downloadedFile.toString())).thenReturn(downloadedFile);
        when(workerClient.transcribe(downloadedFile.toString(), null, "small")).thenReturn(
                new TranscriptionWorkerClient.TranscriptionResult(
                        "COMPLETED", "small", "cpu", "int8", "en", 0.99, 12.0,
                        List.of(new TranscriptionWorkerClient.WorkerSegment(1, "SPEAKER_00", "00:00:00", "00:00:05", "Review Q4 roadmap.")),
                        "Review Q4 roadmap.", null, null
                )
        );

        UploadMediaResponse response = service.importMediaFromUrl(1L, 3L, new ImportMediaUrlRequest(url), user);

        assertThat(response.getMedia().getSourceOrigin()).isEqualTo("URL_IMPORT");
        assertThat(response.getMedia().getSourceProvider()).isEqualTo("DIRECT_HTTPS");
        assertThat(response.getMedia().getSourceUrl()).isEqualTo("https://cdn.example.com/recordings/standup.mp4?[REDACTED]");
        verify(workerClient, times(1)).transcribe(downloadedFile.toString(), null, "small");
        verify(transcriptService, times(1)).ingestMediaTranscript(eq(meeting), any(MeetingMedia.class), anyList(),
                eq("Review Q4 roadmap."), eq("en"), anyString(), eq(0), eq(user));
    }

    @Test
    @DisplayName("Should prevent duplicate URL submissions when active or completed job exists")
    void testImportMediaFromUrlDuplicateRejected() throws Exception {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 2L)).thenReturn(true);
        when(meetingRepository.findByIdAndWorkspaceId(3L, 1L)).thenReturn(Optional.of(meeting));

        String url = "https://cdn.example.com/recordings/standup.mp4";
        RemoteMediaFetchService.ValidatedSourceUrl validated = new RemoteMediaFetchService.ValidatedSourceUrl(
                url, url, "dupHash", RemoteMediaFetchService.SourceProvider.DIRECT_HTTPS,
                "standup.mp4", MeetingMedia.MediaType.VIDEO, InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34})
        );
        when(remoteMediaFetchService.validateSourceUrl(url)).thenReturn(validated);

        MeetingMedia existing = new MeetingMedia();
        existing.setId(88L);
        TranscriptionJob completed = new TranscriptionJob(existing);
        completed.setStatus(TranscriptionJob.Status.COMPLETED);
        when(mediaRepository.findByMeetingIdAndSourceUrlSha256OrderByCreatedAtDesc(3L, "dupHash"))
                .thenReturn(List.of(existing));
        when(jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(88L)).thenReturn(Optional.of(completed));

        assertThatThrownBy(() -> service.importMediaFromUrl(1L, 3L, new ImportMediaUrlRequest(url), user))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already been imported");
    }

    @Test
    @DisplayName("Should deny URL import when user is not a workspace member")
    void testImportMediaFromUrlUnauthorized() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> service.importMediaFromUrl(1L, 3L, new ImportMediaUrlRequest("https://cdn.example.com/a.mp4"), user))
                .isInstanceOf(AccessDeniedException.class);
    }
}


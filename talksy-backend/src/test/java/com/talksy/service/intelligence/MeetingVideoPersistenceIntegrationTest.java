package com.talksy.service.intelligence;

import com.talksy.dto.MediaDto;
import com.talksy.dto.TranscriptionJobDto;
import com.talksy.dto.UploadMediaResponse;
import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.service.MediaTranscriptionService;
import com.talksy.service.TranscriptionWorkerClient;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MeetingVideoPersistenceIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private MeetingRepository meetingRepository;
    @Autowired private MeetingMediaRepository mediaRepository;
    @Autowired private TranscriptionJobRepository jobRepository;
    @Autowired private TranscriptRepository transcriptRepository;
    @Autowired private TranscriptSegmentRepository segmentRepository;
    @Autowired private ConversationInsightRepository insightRepository;
    @Autowired private TaskRepository taskRepository;

    @Autowired private MediaTranscriptionService mediaTranscriptionService;

    @MockitoBean
    private TranscriptionWorkerClient workerClient;

    private User testUser;
    private Workspace workspace;
    private Meeting meeting;
    private Long uploadedMediaId;
    private Long createdJobId;
    private TranscriptionWorkerClient.TranscriptionResult mockResult;

    @BeforeAll
    void setUpAll() {
        String ts = String.valueOf(System.currentTimeMillis());

        testUser = new User();
        testUser.setEmail("video_test_" + ts + "@talksy.test");
        testUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        testUser.setFullName("Video Test Engineer");
        testUser = userRepository.save(testUser);

        workspace = new Workspace();
        workspace.setName("Video WS " + ts);
        workspace.setSlug("video-ws-" + ts);
        workspace.setOwner(testUser);
        workspace = workspaceRepository.save(workspace);

        WorkspaceMembership mem = new WorkspaceMembership();
        mem.setWorkspace(workspace);
        mem.setUser(testUser);
        mem.setRole("ADMIN");
        workspaceMembershipRepository.save(mem);

        meeting = new Meeting();
        meeting.setWorkspace(workspace);
        meeting.setTitle("Real Video Transcription Meeting");
        meeting.setDescription("Testing MP4 video ingestion and conversational intelligence");
        meeting.setCreatedBy(testUser);
        meeting.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        meeting.setScheduledEndTime(LocalDateTime.now().plusHours(2));
        meeting = meetingRepository.save(meeting);

        TranscriptionWorkerClient.WorkerSegment seg1 = new TranscriptionWorkerClient.WorkerSegment(
                1, null, "00:00:00.000", "00:00:04.260", "We decided to finalize the video pipeline today."
        );
        TranscriptionWorkerClient.WorkerSegment seg2 = new TranscriptionWorkerClient.WorkerSegment(
                2, null, "00:00:04.260", "00:00:06.700", "I will deploy the video worker by Friday at 5 PM."
        );

        mockResult = new TranscriptionWorkerClient.TranscriptionResult(
                "COMPLETED",
                "small",
                "cuda",
                "int8_float16",
                "en",
                0.9950,
                6.97,
                List.of(seg1, seg2),
                "We decided to finalize the video pipeline today. I will deploy the video worker by Friday at 5 PM.",
                null,
                null
        );
    }

    @BeforeEach
    void stubWorker() {
        when(workerClient.transcribe(any(), any(), any())).thenReturn(mockResult);
    }

    @Test
    @Order(1)
    @DisplayName("Should ingest real MP4 video file, persist MeetingMedia, and process video segments")
    void testUploadAndProcessRealVideo() throws Exception {
        // Load actual video file bytes if present, or fallback to valid MP4 magic header
        File videoFile = new File("E:\\MiniProject 2026\talksy-transcriber\\sample_meeting_video.mp4");
        byte[] videoBytes = videoFile.exists() ? Files.readAllBytes(videoFile.toPath()) : new byte[] { 0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70, 0x34, 0x32 };

        MockMultipartFile multipartFile = new MockMultipartFile(
                "file",
                "sample_meeting_video.mp4",
                "video/mp4",
                videoBytes
        );

        UploadMediaResponse response = mediaTranscriptionService.uploadMedia(
                workspace.getId(),
                meeting.getId(),
                multipartFile,
                testUser
        );

        assertThat(response).isNotNull();
        MediaDto mediaDto = response.getMedia();
        assertThat(mediaDto.getMediaType()).isEqualTo("VIDEO");
        assertThat(mediaDto.getOriginalFilename()).isEqualTo("sample_meeting_video.mp4");
        assertThat(mediaDto.getChecksumSha256()).isNotBlank();
        uploadedMediaId = mediaDto.getId();
        createdJobId = response.getJob().getId();

        // Await background execution on transcriptionExecutor
        int attempts = 0;
        TranscriptionJob completedJob = null;
        while (attempts++ < 40) {
            completedJob = jobRepository.findById(createdJobId).orElseThrow();
            if (completedJob.getStatus() == TranscriptionJob.Status.COMPLETED || completedJob.getStatus() == TranscriptionJob.Status.FAILED) {
                break;
            }
            Thread.sleep(150);
        }

        assertThat(completedJob.getStatus()).isEqualTo(TranscriptionJob.Status.COMPLETED);
        assertThat(completedJob.getProcessingDevice()).isEqualTo("cuda");
        assertThat(completedJob.getComputeType()).isEqualTo("int8_float16");
        assertThat(completedJob.getDetectedLanguage()).isEqualTo("en");

        // Verify MySQL persistence of Transcript with VIDEO_TRANSCRIPTION
        List<Transcript> transcripts = transcriptRepository.findByMeetingIdOrderByCreatedAtDesc(meeting.getId());
        assertThat(transcripts).isNotEmpty();
        Transcript savedTranscript = transcripts.get(0);
        assertThat(savedTranscript.getSourceType()).isEqualTo(Transcript.SourceType.VIDEO_TRANSCRIPTION);
        assertThat(savedTranscript.getSourceMedia()).isNotNull();
        assertThat(savedTranscript.getSourceMedia().getId()).isEqualTo(uploadedMediaId);
        assertThat(savedTranscript.getProcessingStatus()).isEqualTo(Transcript.ProcessingStatus.PROCESSED);

        // Verify segments persistence
        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(savedTranscript.getId());
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).getContent()).contains("finalize the video pipeline");
        assertThat(segments.get(1).getContent()).contains("deploy the video worker");

        // Verify Conversation Intelligence insights
        List<ConversationInsight> insights = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meeting.getId());
        assertThat(insights).isNotEmpty();
        boolean hasDecision = insights.stream().anyMatch(i -> i.getInsightType() == ConversationInsight.InsightType.DECISION);
        assertThat(hasDecision).as("Should have extracted decision insight from video transcript").isTrue();

        // Verify task auto-creation in MySQL tasks table
        List<Task> meetingTasks = taskRepository.findByWorkspaceId(workspace.getId());
        assertThat(meetingTasks).isNotEmpty();
        boolean hasTask = meetingTasks.stream().anyMatch(t -> t.getTitle().contains("deploy the video worker") || t.getSourceMeeting() != null);
        assertThat(hasTask).as("Should auto-create task from video transcript").isTrue();
    }

    @Test
    @Order(2)
    @DisplayName("Should handle job retry idempotently without duplicating transcripts or tasks")
    void testRetryJobIdempotency() throws Exception {
        assertThat(createdJobId).isNotNull();

        // 1. Manually mark the job as FAILED to simulate a recoverable error
        TranscriptionJob job = jobRepository.findById(createdJobId).orElseThrow();
        job.setStatus(TranscriptionJob.Status.FAILED);
        job.setErrorCode("SIMULATED_TEST_FAILURE");
        job.setErrorMessage("Simulated error for retry testing");
        jobRepository.save(job);

        long initialTranscriptCount = transcriptRepository.findByMeetingIdOrderByCreatedAtDesc(meeting.getId()).size();
        long initialTaskCount = taskRepository.findByWorkspaceId(workspace.getId()).size();

        // 2. Trigger retry
        TranscriptionJobDto retriedJob = mediaTranscriptionService.retryJob(
                workspace.getId(),
                meeting.getId(),
                uploadedMediaId,
                testUser
        );

        assertThat(retriedJob.getStatus()).isEqualTo("QUEUED");
        assertThat(retriedJob.getAttemptCount()).isGreaterThan(1);

        // 3. Await background retry completion
        int attempts = 0;
        TranscriptionJob finalJob = null;
        while (attempts++ < 40) {
            finalJob = jobRepository.findById(createdJobId).orElseThrow();
            if (finalJob.getStatus() == TranscriptionJob.Status.COMPLETED) {
                break;
            }
            Thread.sleep(150);
        }

        assertThat(finalJob.getStatus()).isEqualTo(TranscriptionJob.Status.COMPLETED);

        // 4. Verify no duplicated transcripts or duplicate tasks in MySQL
        long postRetryTranscriptCount = transcriptRepository.findByMeetingIdOrderByCreatedAtDesc(meeting.getId()).size();
        long postRetryTaskCount = taskRepository.findByWorkspaceId(workspace.getId()).size();

        assertThat(postRetryTranscriptCount).isEqualTo(initialTranscriptCount);
        assertThat(postRetryTaskCount).isEqualTo(initialTaskCount);
    }
}

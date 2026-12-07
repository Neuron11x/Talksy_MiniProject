package com.talksy.service.intelligence;

import com.talksy.dto.MediaDto;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MeetingMediaPersistenceIntegrationTest {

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

    private static User testUser;
    private static Workspace workspace;
    private static Meeting meeting;

    @BeforeEach
    void setUp() {
        if (testUser != null) return;

        String ts = String.valueOf(System.currentTimeMillis());

        testUser = new User();
        testUser.setEmail("media_test_" + ts + "@talksy.test");
        testUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        testUser.setFullName("Media Test User");
        testUser = userRepository.save(testUser);

        workspace = new Workspace();
        workspace.setName("Media WS " + ts);
        workspace.setSlug("media-ws-" + ts);
        workspace.setOwner(testUser);
        workspace = workspaceRepository.save(workspace);

        WorkspaceMembership mem = new WorkspaceMembership();
        mem.setWorkspace(workspace);
        mem.setUser(testUser);
        mem.setRole("ADMIN");
        workspaceMembershipRepository.save(mem);

        meeting = new Meeting();
        meeting.setWorkspace(workspace);
        meeting.setTitle("Sprint Standup Audio Meeting");
        meeting.setDescription("Discussion of tasks and deployment");
        meeting.setCreatedBy(testUser);
        meeting.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        meeting.setScheduledEndTime(LocalDateTime.now().plusHours(2));
        meeting = meetingRepository.save(meeting);
    }

    @Test
    @Order(1)
    @DisplayName("Should upload media and execute full pipeline with intelligence extraction")
    void testUploadAndProcessMedia() {
        // Prepare mock worker response
        TranscriptionWorkerClient.WorkerSegment seg1 = new TranscriptionWorkerClient.WorkerSegment(
                1, null, "00:00:01.000", "00:00:04.500", "Good morning everyone, let's start the sync."
        );
        TranscriptionWorkerClient.WorkerSegment seg2 = new TranscriptionWorkerClient.WorkerSegment(
                2, null, "00:00:05.000", "00:00:09.000", "I will deploy the new backend build by Friday at 5 PM."
        );
        TranscriptionWorkerClient.WorkerSegment seg3 = new TranscriptionWorkerClient.WorkerSegment(
                3, null, "00:00:10.000", "00:00:14.000", "We decided to use faster-whisper for local transcription."
        );

        TranscriptionWorkerClient.TranscriptionResult mockResult = new TranscriptionWorkerClient.TranscriptionResult(
                "COMPLETED",
                "small",
                "cuda",
                "float16",
                "en",
                0.985,
                14.5,
                List.of(seg1, seg2, seg3),
                "Good morning everyone, let's start the sync. I will deploy the new backend build by Friday at 5 PM. We decided to use faster-whisper for local transcription.",
                null,
                null
        );

        when(workerClient.transcribe(any(), any(), any())).thenReturn(mockResult);

        // Upload media file
        byte[] audioBytes = "RIFF....WAVEfmt ....data....fake audio bytes".getBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "standup_recording.wav", "audio/wav", audioBytes
        );

        UploadMediaResponse uploadResponse = mediaTranscriptionService.uploadMedia(
                workspace.getId(), meeting.getId(), file, testUser
        );

        assertThat(uploadResponse).isNotNull();
        assertThat(uploadResponse.getMedia()).isNotNull();
        assertThat(uploadResponse.getJob()).isNotNull();

        Long mediaId = uploadResponse.getMedia().getId();
        Long jobId = uploadResponse.getJob().getId();

        // Await async completion of transcription job
        long start = System.currentTimeMillis();
        TranscriptionJob dbJob = jobRepository.findById(jobId).orElseThrow();
        while (dbJob.getStatus() != TranscriptionJob.Status.COMPLETED &&
               dbJob.getStatus() != TranscriptionJob.Status.FAILED &&
               (System.currentTimeMillis() - start) < 10000) {
            try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            dbJob = jobRepository.findById(jobId).orElseThrow();
        }

        assertThat(dbJob.getStatus()).isEqualTo(TranscriptionJob.Status.COMPLETED);

        // Verify media entity in DB
        MeetingMedia dbMedia = mediaRepository.findById(mediaId).orElseThrow();
        assertThat(dbMedia.getOriginalFilename()).isEqualTo("standup_recording.wav");
        assertThat(dbMedia.getMediaType()).isEqualTo(MeetingMedia.MediaType.AUDIO);
        assertThat(dbMedia.getDurationSeconds()).isEqualTo(14.5);
        assertThat(dbMedia.getChecksumSha256()).isNotBlank();

        // Verify transcription job in DB
        dbJob = jobRepository.findById(jobId).orElseThrow();
        assertThat(dbJob.getStatus()).isEqualTo(TranscriptionJob.Status.COMPLETED);
        assertThat(dbJob.getProcessingDevice()).isEqualTo("cuda");
        assertThat(dbJob.getComputeType()).isEqualTo("float16");
        assertThat(dbJob.getDetectedLanguage()).isEqualTo("en");
        assertThat(dbJob.getCompletedAt()).isNotNull();

        // Verify transcript persisted with source_media_id and AUDIO_TRANSCRIPTION
        Transcript dbTranscript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meeting.getId())
                .orElseThrow();
        assertThat(dbTranscript.getSourceType()).isEqualTo(Transcript.SourceType.AUDIO_TRANSCRIPTION);
        assertThat(dbTranscript.getSourceMedia()).isNotNull();
        assertThat(dbTranscript.getSourceMedia().getId()).isEqualTo(mediaId);
        assertThat(dbTranscript.getProcessingStatus()).isEqualTo(Transcript.ProcessingStatus.PROCESSED);

        // Verify segments
        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(dbTranscript.getId());
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0).getContent()).contains("Good morning everyone");
        assertThat(segments.get(1).getContent()).contains("deploy the new backend build");
        assertThat(segments.get(2).getContent()).contains("We decided to use faster-whisper");

        // Verify Conversation Intelligence extracted tasks & insights
        List<ConversationInsight> insights = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meeting.getId());
        assertThat(insights).isNotEmpty();

        boolean hasTask = insights.stream().anyMatch(i -> i.getInsightType() == ConversationInsight.InsightType.TASK);
        boolean hasDecision = insights.stream().anyMatch(i -> i.getInsightType() == ConversationInsight.InsightType.DECISION);
        assertThat(hasTask).isTrue();
        assertThat(hasDecision).isTrue();

        // Verify meeting-linked tasks
        List<Task> meetingTasks = taskRepository.findByWorkspaceId(workspace.getId());
        assertThat(meetingTasks).isNotEmpty();
        assertThat(meetingTasks.stream().anyMatch(t -> t.getSourceMeeting() != null && t.getSourceMeeting().getId().equals(meeting.getId()))).isTrue();
    }
}

package com.talksy.service.intelligence;

import com.talksy.dto.AddParticipantRequest;
import com.talksy.dto.CreateMeetingRequest;
import com.talksy.dto.MeetingDto;
import com.talksy.dto.TranscriptDto;
import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.service.MeetingService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MeetingPersistenceIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private MeetingRepository meetingRepository;
    @Autowired private MeetingParticipantRepository participantRepository;
    @Autowired private TranscriptRepository transcriptRepository;
    @Autowired private TranscriptSegmentRepository segmentRepository;
    @Autowired private ConversationInsightRepository insightRepository;
    @Autowired private TaskRepository taskRepository;

    @Autowired private MeetingService meetingService;
    @Autowired private TranscriptService transcriptService;

    private static User hostUser;
    private static User attendeeUser;
    private static Workspace workspace;
    private static Long createdMeetingId;

    @BeforeEach
    void setUpFixtures() {
        if (hostUser != null) return; // run once for the class

        String ts = String.valueOf(System.currentTimeMillis());

        hostUser = new User();
        hostUser.setEmail("meeting_host_" + ts + "@talksy.test");
        hostUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        hostUser.setFullName("Meeting Host");
        hostUser = userRepository.save(hostUser);

        attendeeUser = new User();
        attendeeUser.setEmail("meeting_attendee_" + ts + "@talksy.test");
        attendeeUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        attendeeUser.setFullName("Meeting Attendee");
        attendeeUser = userRepository.save(attendeeUser);

        workspace = new Workspace();
        workspace.setName("Meeting Test WS " + ts);
        workspace.setSlug("meeting-ws-" + ts);
        workspace.setOwner(hostUser);
        workspace = workspaceRepository.save(workspace);

        WorkspaceMembership wm1 = new WorkspaceMembership();
        wm1.setWorkspace(workspace);
        wm1.setUser(hostUser);
        wm1.setRole("ADMIN");
        workspaceMembershipRepository.save(wm1);

        WorkspaceMembership wm2 = new WorkspaceMembership();
        wm2.setWorkspace(workspace);
        wm2.setUser(attendeeUser);
        wm2.setRole("MEMBER");
        workspaceMembershipRepository.save(wm2);
    }

    @Test
    @Order(1)
    @DisplayName("Meeting and HOST participant persist correctly in MySQL")
    void testMeetingCreationPersistence() {
        CreateMeetingRequest req = new CreateMeetingRequest();
        req.setTitle("Architecture Review");
        req.setDescription("Review MySQL V5 schema and transcript services");
        req.setScheduledStartTime(LocalDateTime.now().plusDays(1).withHour(10).withMinute(0));
        req.setScheduledEndTime(LocalDateTime.now().plusDays(1).withHour(11).withMinute(0));
        req.setTimezone("UTC");
        req.setMeetingUrl("https://meet.talksy.test/room-arch");

        MeetingDto meeting = meetingService.createMeeting(workspace.getId(), req, hostUser);
        createdMeetingId = meeting.getId();

        assertThat(createdMeetingId).isNotNull();
        assertThat(meeting.getTitle()).isEqualTo("Architecture Review");
        assertThat(meeting.getStatus()).isEqualTo("SCHEDULED");
        assertThat(meeting.getParticipantCount()).isEqualTo(1);

        // Verify in DB
        Meeting dbMeeting = meetingRepository.findById(createdMeetingId).orElseThrow();
        assertThat(dbMeeting.getTitle()).isEqualTo("Architecture Review");
        assertThat(dbMeeting.getCreatedBy().getId()).isEqualTo(hostUser.getId());

        List<MeetingParticipant> participants = participantRepository.findByMeetingId(createdMeetingId);
        assertThat(participants).hasSize(1);
        assertThat(participants.get(0).getUser().getId()).isEqualTo(hostUser.getId());
        assertThat(participants.get(0).getRole()).isEqualTo(MeetingParticipant.ParticipantRole.HOST);
    }

    @Test
    @Order(2)
    @DisplayName("Adding workspace participant persists with unique constraint")
    void testAddParticipantPersistence() {
        AddParticipantRequest req = new AddParticipantRequest(attendeeUser.getId(), "ATTENDEE");
        meetingService.addParticipant(workspace.getId(), createdMeetingId, req, hostUser);

        List<MeetingParticipant> participants = participantRepository.findByMeetingId(createdMeetingId);
        assertThat(participants).hasSize(2);

        boolean hasAttendee = participants.stream().anyMatch(p -> p.getUser().getId().equals(attendeeUser.getId()));
        assertThat(hasAttendee).isTrue();
    }

    @Test
    @Order(3)
    @DisplayName("Transcript ingestion parses segments and auto-creates Task and ConversationInsight in MySQL")
    void testTranscriptIngestionAndIntelligencePersistence() {
        String transcriptText = """
                WEBVTT - Sprint Sync

                00:00:01.000 --> 00:00:06.000
                <v Meeting Host>Welcome everyone to our sync.</v>

                00:00:07.000 --> 00:00:15.000
                <v Meeting Attendee>I will finish the deployment by tomorrow at 5 PM.</v>

                00:00:16.000 --> 00:00:22.000
                <v Meeting Host>Decision: We decided to deploy to production on Friday.</v>
                """;

        TranscriptDto result = transcriptService.ingestPastedText(workspace.getId(), createdMeetingId, transcriptText, "en", hostUser);

        assertThat(result).isNotNull();
        assertThat(result.getProcessingStatus()).isEqualTo("PROCESSED");
        assertThat(result.getSegmentCount()).isEqualTo(3);

        // Verify segments in MySQL
        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(result.getId());
        assertThat(segments).hasSize(3);
        assertThat(segments.get(1).getSpeakerLabel()).isEqualTo("Meeting Attendee");
        assertThat(segments.get(1).getContent()).contains("finish the deployment by tomorrow at 5 PM");

        // Verify meeting insights persisted
        List<ConversationInsight> insights = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(createdMeetingId);
        assertThat(insights).isNotEmpty();

        boolean hasTaskInsight = insights.stream().anyMatch(i -> i.getInsightType() == ConversationInsight.InsightType.TASK);
        assertThat(hasTaskInsight).isTrue();

        ConversationInsight taskInsight = insights.stream()
                .filter(i -> i.getInsightType() == ConversationInsight.InsightType.TASK)
                .findFirst().orElseThrow();
        assertThat(taskInsight.getSourceType()).isEqualTo(ConversationInsight.SourceType.MEETING_TRANSCRIPT);
        assertThat(taskInsight.getSourceMeeting().getId()).isEqualTo(createdMeetingId);

        // Verify linked Task created in MySQL
        assertThat(taskInsight.getLinkedTask()).isNotNull();
        Task createdTask = taskRepository.findById(taskInsight.getLinkedTask().getId()).orElseThrow();
        assertThat(createdTask.getSource()).isEqualTo("AI");
        assertThat(createdTask.getSourceMeeting().getId()).isEqualTo(createdMeetingId);
        assertThat(createdTask.getTitle()).contains("Finish the deployment");
    }

    @Test
    @Order(4)
    @DisplayName("Reprocessing the same transcript text is idempotent and does not duplicate insights or tasks")
    void testReprocessingIsIdempotent() {
        int initialInsightsCount = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(createdMeetingId).size();
        int initialTasksCount = taskRepository.findByWorkspaceId(workspace.getId()).size();

        String transcriptText = """
                WEBVTT - Sprint Sync

                00:00:01.000 --> 00:00:06.000
                <v Meeting Host>Welcome everyone to our sync.</v>

                00:00:07.000 --> 00:00:15.000
                <v Meeting Attendee>I will finish the deployment by tomorrow at 5 PM.</v>

                00:00:16.000 --> 00:00:22.000
                <v Meeting Host>Decision: We decided to deploy to production on Friday.</v>
                """;

        transcriptService.ingestPastedText(workspace.getId(), createdMeetingId, transcriptText, "en", hostUser);

        int afterInsightsCount = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(createdMeetingId).size();
        int afterTasksCount = taskRepository.findByWorkspaceId(workspace.getId()).size();

        assertThat(afterInsightsCount).isEqualTo(initialInsightsCount);
        assertThat(afterTasksCount).isEqualTo(initialTasksCount);
    }
}

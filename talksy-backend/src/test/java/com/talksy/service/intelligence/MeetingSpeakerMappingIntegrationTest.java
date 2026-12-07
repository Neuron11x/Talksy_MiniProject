package com.talksy.service.intelligence;

import com.talksy.dto.SaveSpeakerMappingRequest;
import com.talksy.dto.SpeakerMappingDto;
import com.talksy.dto.SpeakerSummaryDto;
import com.talksy.dto.TranscriptDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import com.talksy.service.TranscriptSpeakerMappingService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MeetingSpeakerMappingIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private MeetingRepository meetingRepository;
    @Autowired private MeetingParticipantRepository participantRepository;
    @Autowired private TranscriptRepository transcriptRepository;
    @Autowired private TranscriptSegmentRepository segmentRepository;
    @Autowired private TranscriptSpeakerMappingRepository mappingRepository;
    @Autowired private ConversationInsightRepository insightRepository;

    @Autowired private TranscriptSpeakerMappingService speakerMappingService;
    @Autowired private TranscriptService transcriptService;

    private User hostUser;
    private User attendeeUser;
    private Workspace workspace;
    private Meeting meeting;
    private MeetingParticipant hostParticipant;
    private MeetingParticipant attendeeParticipant;
    private Transcript transcript;

    @BeforeAll
    void initData() {
        String ts = String.valueOf(System.currentTimeMillis());

        hostUser = new User();
        hostUser.setEmail("host_" + ts + "@talksy.test");
        hostUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        hostUser.setFullName("Alice Host");
        hostUser.setDisplayName("Alice");
        hostUser = userRepository.save(hostUser);

        attendeeUser = new User();
        attendeeUser.setEmail("attendee_" + ts + "@talksy.test");
        attendeeUser.setPasswordHash("$2a$10$abcdefghijklmnopqrstuvwxyzABCDEF");
        attendeeUser.setFullName("Bob Attendee");
        attendeeUser.setDisplayName("Bob");
        attendeeUser = userRepository.save(attendeeUser);

        workspace = new Workspace();
        workspace.setName("Speaker WS " + ts);
        workspace.setSlug("speaker-ws-" + ts);
        workspace.setOwner(hostUser);
        workspace = workspaceRepository.save(workspace);

        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace);
        m1.setUser(hostUser);
        m1.setRole("ADMIN");
        workspaceMembershipRepository.save(m1);

        WorkspaceMembership m2 = new WorkspaceMembership();
        m2.setWorkspace(workspace);
        m2.setUser(attendeeUser);
        m2.setRole("MEMBER");
        workspaceMembershipRepository.save(m2);

        meeting = new Meeting();
        meeting.setWorkspace(workspace);
        meeting.setCreatedBy(hostUser);
        meeting.setTitle("Diarization Test Meeting " + ts);
        meeting.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        meeting.setScheduledEndTime(LocalDateTime.now().plusHours(2));
        meeting.setStatus(Meeting.MeetingStatus.COMPLETED);
        meeting = meetingRepository.save(meeting);

        hostParticipant = participantRepository.save(
                new MeetingParticipant(meeting, hostUser, MeetingParticipant.ParticipantRole.HOST, MeetingParticipant.ParticipantStatus.ATTENDED)
        );
        attendeeParticipant = participantRepository.save(
                new MeetingParticipant(meeting, attendeeUser, MeetingParticipant.ParticipantRole.ATTENDEE, MeetingParticipant.ParticipantStatus.ATTENDED)
        );

        // Create transcript with diarized segments
        transcript = new Transcript();
        transcript.setMeeting(meeting);
        transcript.setSourceType(Transcript.SourceType.AUDIO_TRANSCRIPTION);
        transcript.setOriginalText("Alice: I will review the deployment.\nBob: I will deploy the worker by Friday.");
        transcript.setLanguage("en");
        transcript.setProcessingStatus(Transcript.ProcessingStatus.PROCESSED);
        transcript.setDiarizationStatus(Transcript.DiarizationStatus.COMPLETED);
        transcript.setSpeakerCount(2);
        transcript = transcriptRepository.save(transcript);

        List<TranscriptSegment> segments = new ArrayList<>();
        segments.add(new TranscriptSegment(
                transcript, 1, "SPEAKER_00", "DIARIZATION", 0.95,
                "00:00:00.000", "00:00:04.000", "I will review the deployment plan."
        ));
        segments.add(new TranscriptSegment(
                transcript, 2, "SPEAKER_01", "DIARIZATION", 0.98,
                "00:00:04.500", "00:00:09.000", "I will deploy the worker by Friday at 5 PM."
        ));
        segments.add(new TranscriptSegment(
                transcript, 3, "SPEAKER_00", "DIARIZATION", 0.88,
                "00:00:09.500", "00:00:12.000", "Sounds like a solid plan."
        ));
        segmentRepository.saveAll(segments);
        transcript.setSegments(segments);
    }

    @Test
    @Order(1)
    void testGetSpeakersAggregatesTurnsAndDurations() {
        List<SpeakerSummaryDto> speakers = speakerMappingService.getSpeakers(
                workspace.getId(), meeting.getId(), hostUser);

        assertThat(speakers).hasSize(2);

        SpeakerSummaryDto s0 = speakers.stream()
                .filter(s -> "SPEAKER_00".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s0.getTotalTurns()).isEqualTo(2);
        assertThat(s0.getTotalDurationSeconds()).isGreaterThan(6.0);
        assertThat(s0.isMapped()).isFalse();
        assertThat(s0.getResolvedDisplayName()).isEqualTo("SPEAKER_00");

        SpeakerSummaryDto s1 = speakers.stream()
                .filter(s -> "SPEAKER_01".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s1.getTotalTurns()).isEqualTo(1);
        assertThat(s1.getTotalDurationSeconds()).isGreaterThan(4.0);
        assertThat(s1.isMapped()).isFalse();
        assertThat(s1.getResolvedDisplayName()).isEqualTo("SPEAKER_01");
    }

    @Test
    @Order(2)
    void testSaveMappingPersistsToMySQLAndUpdatesSpeakerSummary() {
        SaveSpeakerMappingRequest request = new SaveSpeakerMappingRequest(
                attendeeParticipant.getId(), null);

        SpeakerMappingDto saved = speakerMappingService.saveMapping(
                workspace.getId(), meeting.getId(), "SPEAKER_01", request, hostUser);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getSpeakerLabel()).isEqualTo("SPEAKER_01");
        assertThat(saved.getParticipantId()).isEqualTo(attendeeParticipant.getId());
        assertThat(saved.getParticipantName()).isEqualTo("Bob");
        assertThat(saved.getResolvedDisplayName()).isEqualTo("Bob");

        // Verify in MySQL
        assertThat(mappingRepository.findByTranscriptIdAndSpeakerLabel(transcript.getId(), "SPEAKER_01"))
                .isPresent();

        // Verify summary is now mapped
        List<SpeakerSummaryDto> speakers = speakerMappingService.getSpeakers(
                workspace.getId(), meeting.getId(), hostUser);
        SpeakerSummaryDto s1 = speakers.stream()
                .filter(s -> "SPEAKER_01".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s1.isMapped()).isTrue();
        assertThat(s1.getParticipantId()).isEqualTo(attendeeParticipant.getId());
        assertThat(s1.getResolvedDisplayName()).isEqualTo("Bob");
    }

    @Test
    @Order(3)
    void testTranscriptSegmentsReflectMappedDisplayName() {
        TranscriptDto transcriptDto = transcriptService.getMeetingTranscript(
                workspace.getId(), meeting.getId(), hostUser);

        assertThat(transcriptDto).isNotNull();
        assertThat(transcriptDto.getSegments()).hasSize(3);

        // SPEAKER_01 should display "Bob"
        var bobSeg = transcriptDto.getSegments().stream()
                .filter(s -> "SPEAKER_01".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(bobSeg.getSpeakerDisplayName()).isEqualTo("Bob");
        assertThat(bobSeg.getSpeakerLabelSource()).isEqualTo("DIARIZATION");
        assertThat(bobSeg.getSpeakerConfidence()).isEqualTo(0.98);

        // SPEAKER_00 is not yet mapped, so display name defaults to "SPEAKER_00"
        var s0Seg = transcriptDto.getSegments().stream()
                .filter(s -> "SPEAKER_00".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s0Seg.getSpeakerDisplayName()).isEqualTo("SPEAKER_00");
    }

    @Test
    @Order(4)
    void testCustomDisplayLabelMapping() {
        SaveSpeakerMappingRequest request = new SaveSpeakerMappingRequest(
                null, "External Architect");

        SpeakerMappingDto saved = speakerMappingService.saveMapping(
                workspace.getId(), meeting.getId(), "SPEAKER_00", request, hostUser);

        assertThat(saved.getSpeakerLabel()).isEqualTo("SPEAKER_00");
        assertThat(saved.getCustomDisplayLabel()).isEqualTo("External Architect");
        assertThat(saved.getResolvedDisplayName()).isEqualTo("External Architect");

        // Verify in transcript DTO
        TranscriptDto transcriptDto = transcriptService.getMeetingTranscript(
                workspace.getId(), meeting.getId(), hostUser);
        var s0Seg = transcriptDto.getSegments().stream()
                .filter(s -> "SPEAKER_00".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s0Seg.getSpeakerDisplayName()).isEqualTo("External Architect");
    }

    @Test
    @Order(5)
    void testNonParticipantValidationFails() {
        SaveSpeakerMappingRequest invalidRequest = new SaveSpeakerMappingRequest(
                999999L, null);

        assertThatThrownBy(() -> speakerMappingService.saveMapping(
                workspace.getId(), meeting.getId(), "SPEAKER_00", invalidRequest, hostUser))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @Order(6)
    void testDeleteMappingRevertsToAnonymousSpeaker() {
        speakerMappingService.deleteMapping(workspace.getId(), meeting.getId(), "SPEAKER_01", hostUser);

        // Verify in MySQL
        assertThat(mappingRepository.findByTranscriptIdAndSpeakerLabel(transcript.getId(), "SPEAKER_01"))
                .isEmpty();

        // Verify speaker summary is unmapped
        List<SpeakerSummaryDto> speakers = speakerMappingService.getSpeakers(
                workspace.getId(), meeting.getId(), hostUser);
        SpeakerSummaryDto s1 = speakers.stream()
                .filter(s -> "SPEAKER_01".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(s1.isMapped()).isFalse();
        assertThat(s1.getResolvedDisplayName()).isEqualTo("SPEAKER_01");

        // Verify segment display name reverted
        TranscriptDto transcriptDto = transcriptService.getMeetingTranscript(
                workspace.getId(), meeting.getId(), hostUser);
        var bobSeg = transcriptDto.getSegments().stream()
                .filter(s -> "SPEAKER_01".equals(s.getSpeakerLabel()))
                .findFirst().orElseThrow();
        assertThat(bobSeg.getSpeakerDisplayName()).isEqualTo("SPEAKER_01");
    }
}

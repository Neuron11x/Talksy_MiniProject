package com.talksy.service.intelligence;

import com.talksy.dto.TranscriptDto;
import com.talksy.entity.*;
import com.talksy.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TranscriptServiceTest {

    @Mock
    private TranscriptRepository transcriptRepository;
    @Mock
    private TranscriptSegmentRepository segmentRepository;
    @Mock
    private MeetingRepository meetingRepository;
    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Spy
    private TranscriptParserService parserService = new TranscriptParserService();
    @Mock
    private ConversationAnalyzer analyzer;
    @Mock
    private ConversationInsightRepository insightRepository;
    @Mock
    private InsightPersistenceHelper persistenceHelper;
    @Mock
    private TranscriptPersistenceHelper transcriptPersistenceHelper;
    @Mock
    private ConversationInsightQueryService insightQueryService;

    @InjectMocks
    private TranscriptService transcriptService;

    private User alice;
    private Workspace workspace;
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        alice = new User();
        alice.setId(1L);
        alice.setEmail("alice@talksy.test");
        alice.setFullName("Alice");

        workspace = new Workspace();
        workspace.setId(10L);
        workspace.setName("Talksy Core");

        meeting = new Meeting();
        meeting.setId(100L);
        meeting.setWorkspace(workspace);
        meeting.setTitle("Sprint Review");
        meeting.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        meeting.setScheduledEndTime(LocalDateTime.now().plusHours(2));
    }

    @Test
    @DisplayName("ingestPastedText creates Transcript, segments, extracts insights, and creates Task for high-confidence action item")
    void testIngestPastedText_CreatesInsightsAndTask() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(meetingRepository.findById(100L)).thenReturn(Optional.of(meeting));

        when(transcriptPersistenceHelper.saveTranscriptAndSegments(any(Transcript.class), anyList()))
                .thenAnswer(i -> {
                    Transcript t = i.getArgument(0);
                    t.setId(1000L);
                    List<TranscriptSegment> segs = i.getArgument(1);
                    long id = 500L;
                    for (TranscriptSegment s : segs) s.setId(id++);
                    t.setSegments(segs);
                    return t;
                });

        // Mock analyzer behavior for the segment text
        when(analyzer.analyze(contains("Finish the documentation"), eq(alice), eq(workspace)))
                .thenReturn(List.of(
                        new ConversationAnalyzer.AnalysisResult(
                                ConversationInsight.InsightType.TASK,
                                "Finish the documentation",
                                "Action item: Finish documentation by tomorrow",
                                "Finish the documentation by tomorrow",
                                alice,
                                LocalDate.now().plusDays(1),
                                "17:00",
                                0.95,
                                ConversationInsight.ConfidenceLabel.HIGH
                        )
                ));

        String text = "Alice: Finish the documentation by tomorrow at 5 PM.";
        TranscriptDto dto = transcriptService.ingestPastedText(10L, 100L, text, "en", alice);

        assertThat(dto).isNotNull();
        assertThat(dto.getProcessingStatus()).isEqualTo("PROCESSED");

        // Verify task and insight persistence
        verify(persistenceHelper).saveInsightWithTask(
                argThat(ci -> ci.getInsightType() == ConversationInsight.InsightType.TASK
                        && ci.getSourceType() == ConversationInsight.SourceType.MEETING_TRANSCRIPT
                        && ci.getSourceMeeting().getId().equals(100L)),
                argThat(task -> task != null
                        && task.getTitle().equals("Finish the documentation")
                        && task.getSource().equals("AI")
                        && task.getSourceMeeting().getId().equals(100L))
        );
    }

    @Test
    @DisplayName("ingestUploadedFile parses VTT file with timestamps and speaker tags")
    void testIngestUploadedFile_Vtt() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(meetingRepository.findById(100L)).thenReturn(Optional.of(meeting));

        when(transcriptPersistenceHelper.saveTranscriptAndSegments(any(Transcript.class), anyList()))
                .thenAnswer(i -> {
                    Transcript t = i.getArgument(0);
                    t.setId(1001L);
                    List<TranscriptSegment> segs = i.getArgument(1);
                    long id = 600L;
                    for (TranscriptSegment s : segs) s.setId(id++);
                    t.setSegments(segs);
                    return t;
                });

        when(analyzer.analyze(anyString(), any(), any())).thenReturn(Collections.emptyList());

        String vttContent = """
                WEBVTT

                00:00:00.000 --> 00:00:05.000
                <v Alice>Hello everyone</v>

                00:00:06.000 --> 00:00:10.000
                <v Bob>Hi Alice</v>
                """;

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "meeting.vtt",
                "text/vtt",
                vttContent.getBytes(StandardCharsets.UTF_8)
        );

        TranscriptDto dto = transcriptService.ingestUploadedFile(10L, 100L, file, alice);

        assertThat(dto).isNotNull();
        assertThat(dto.getSourceType()).isEqualTo("VTT");
        assertThat(dto.getSourceFilename()).isEqualTo("meeting.vtt");
        assertThat(dto.getProcessingStatus()).isEqualTo("PROCESSED");
    }

    @Test
    @DisplayName("Idempotent deduplication skips re-saving duplicate meeting insight")
    void testDeduplication_SkipsDuplicateFingerprint() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(meetingRepository.findById(100L)).thenReturn(Optional.of(meeting));

        when(transcriptPersistenceHelper.saveTranscriptAndSegments(any(Transcript.class), anyList()))
                .thenAnswer(i -> {
                    Transcript t = i.getArgument(0);
                    t.setId(1002L);
                    List<TranscriptSegment> segs = i.getArgument(1);
                    long id = 700L;
                    for (TranscriptSegment s : segs) s.setId(id++);
                    t.setSegments(segs);
                    return t;
                });

        when(analyzer.analyze(anyString(), any(), any())).thenReturn(List.of(
                new ConversationAnalyzer.AnalysisResult(
                        ConversationInsight.InsightType.DECISION,
                        "Use PostgreSQL",
                        "Decision made",
                        "Decision: Use PostgreSQL",
                        null,
                        null,
                        null,
                        0.90,
                        ConversationInsight.ConfidenceLabel.HIGH
                )
        ));

        // Simulate that fingerprint already exists
        when(insightRepository.existsByWorkspaceIdAndContentFingerprint(eq(10L), anyString())).thenReturn(true);

        String text = "Decision: Use PostgreSQL";
        transcriptService.ingestPastedText(10L, 100L, text, "en", alice);

        // Verify saveInsightWithTask is NOT called because fingerprint exists
        verify(persistenceHelper, never()).saveInsightWithTask(any(), any());
    }

    @Test
    @DisplayName("Empty uploaded file throws IllegalArgumentException")
    void testEmptyFileThrows() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(meetingRepository.findById(100L)).thenReturn(Optional.of(meeting));

        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);

        assertThatThrownBy(() -> transcriptService.ingestUploadedFile(10L, 100L, emptyFile, alice))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }
}

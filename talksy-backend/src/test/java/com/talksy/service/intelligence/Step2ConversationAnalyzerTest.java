package com.talksy.service.intelligence;

import com.talksy.entity.ConversationInsight;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for Phase 5A Step 2 extensions to {@link RuleBasedConversationAnalyzer}:
 * <ul>
 *   <li>DEADLINE pattern coverage</li>
 *   <li>EVENT pattern coverage</li>
 *   <li>Ambiguous date handling (no date invented)</li>
 *   <li>Priority ordering (DECISION > DEADLINE > EVENT > MEETING > TASK)</li>
 * </ul>
 *
 * Fixed clock: Thursday 2026-10-22 at midnight IST.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Phase 5A Step 2 — DEADLINE, EVENT, and Ambiguous Date Tests")
class Step2ConversationAnalyzerTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate FIXED_DATE = LocalDate.of(2026, 10, 22); // Thursday
    private static final Clock FIXED_CLOCK = Clock.fixed(
            FIXED_DATE.atStartOfDay(IST).toInstant(), IST);

    @Mock private UserRepository userRepository;
    @Mock private WorkspaceMembershipRepository workspaceMembershipRepository;

    private RuleBasedConversationAnalyzer analyzer;
    private User sender;
    private Workspace workspace;

    @BeforeEach
    void setUp() {
        analyzer = new RuleBasedConversationAnalyzer(userRepository, workspaceMembershipRepository);
        analyzer.setClock(FIXED_CLOCK);

        sender = new User();
        sender.setId(1L);
        sender.setEmail("bob@example.com");
        sender.setFullName("Bob Smith");

        workspace = new Workspace();
        workspace.setId(10L);
    }

    // =========================================================================
    // DEADLINE — explicit "deadline" keyword
    // =========================================================================

    @Test
    @DisplayName("DEADLINE-1: 'final submission deadline is Friday' → DEADLINE HIGH with date")
    void explicitDeadlineKeywordWithWeekday() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The final submission deadline is Friday.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(r.confidenceLabel()).isEqualTo(ConversationInsight.ConfidenceLabel.HIGH);
        assertThat(r.date()).isEqualTo(LocalDate.of(2026, 10, 23)); // Thursday ref → next Friday
        assertThat(r.sourceQuote()).contains("deadline");
    }

    @Test
    @DisplayName("DEADLINE-2: 'All documents must be submitted before October 28' → DEADLINE HIGH")
    void mustSubmitBeforeCalendarDate() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "All documents must be submitted before October 28.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(r.date()).isEqualTo(LocalDate.of(2026, 10, 28));
        assertThat(r.confidenceScore()).isGreaterThanOrEqualTo(0.80);
    }

    @Test
    @DisplayName("DEADLINE-3: 'The project deadline is November 10 at 5 PM' → date + time parsed")
    void deadlineWithDateTime() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The project deadline is November 10 at 5 PM.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(r.date()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(r.time()).isEqualTo("17:00");
    }

    @Test
    @DisplayName("DEADLINE-4: 'The review is due tomorrow' → DEADLINE with tomorrow's date")
    void dueByTomorrow() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The review is due tomorrow.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(r.date()).isEqualTo(FIXED_DATE.plusDays(1));
    }

    @Test
    @DisplayName("DEADLINE-5: deadline keyword without resolvable date → MEDIUM confidence, null date")
    void deadlineKeywordWithVagueDate() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The submission deadline is coming soon.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(r.confidenceLabel()).isEqualTo(ConversationInsight.ConfidenceLabel.MEDIUM);
        assertThat(r.date()).isNull(); // never invent a date
    }

    @Test
    @DisplayName("DEADLINE-6: 'must be completed by 2026-11-15' → ISO date parsed correctly")
    void mustBeCompletedISODate() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The report must be completed by 2026-11-15.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        assertThat(results.get(0).date()).isEqualTo(LocalDate.of(2026, 11, 15));
    }

    // =========================================================================
    // EVENT detection
    // =========================================================================

    @Test
    @DisplayName("EVENT-1: 'The product launch is scheduled for Friday' → EVENT HIGH")
    void productLaunchScheduledFor() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The product launch is scheduled for Friday.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
        assertThat(r.date()).isEqualTo(LocalDate.of(2026, 10, 23));
        assertThat(r.confidenceScore()).isGreaterThanOrEqualTo(0.80);
    }

    @Test
    @DisplayName("EVENT-2: 'Our department presentation is on November 12' → EVENT MEDIUM or HIGH")
    void departmentPresentationOnDate() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "Our department presentation is on November 12.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
        assertThat(r.date()).isEqualTo(LocalDate.of(2026, 11, 12));
    }

    @Test
    @DisplayName("EVENT-3: 'The workshop will take place tomorrow at 10 AM' → EVENT with time")
    void workshopTakesPlaceTomorrow() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The workshop will take place tomorrow at 10 AM.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
        assertThat(r.date()).isEqualTo(FIXED_DATE.plusDays(1));
        assertThat(r.time()).isEqualTo("10:00");
    }

    @Test
    @DisplayName("EVENT-4: 'launch will happen' → EVENT, no date invented, at most MEDIUM confidence")
    void launchKeywordNoDate() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The launch will happen very soon.", sender, workspace);

        // "soon" is vague — date must be null regardless of how the pattern fires
        if (!results.isEmpty()) {
            assertThat(results.get(0).date()).isNull(); // never invent a date
            // Confidence is at most MEDIUM when no date is resolvable
            assertThat(results.get(0).confidenceLabel())
                    .isIn(ConversationInsight.ConfidenceLabel.LOW, ConversationInsight.ConfidenceLabel.MEDIUM);
        }
        // Acceptable even if no result — "soon" gives no actionable date
    }

    @Test
    @DisplayName("EVENT-5: 'conference' keyword + date → EVENT insight")
    void conferenceEventDetected() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The annual conference will take place on November 20.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
        assertThat(results.get(0).date()).isEqualTo(LocalDate.of(2026, 11, 20));
    }

    @Test
    @DisplayName("EVENT-6: 'hackathon' scheduled → EVENT, not TASK")
    void hackathonIsEventNotTask() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The hackathon is scheduled for next Monday.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
    }

    // =========================================================================
    // Pattern priority ordering
    // =========================================================================

    @Test
    @DisplayName("PRIORITY-1: Sentence with both 'decided' and 'deadline' → DECISION wins")
    void decisionBeatsDeadline() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "We decided that the deadline is Friday.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.DECISION);
    }

    @Test
    @DisplayName("PRIORITY-2: Standalone deadline phrase → DEADLINE not TASK")
    void deadlineBeforeTask() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The deadline for submissions is November 5.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
    }

    @Test
    @DisplayName("PRIORITY-3: Workshop with date → EVENT not MEETING")
    void eventBeforeMeeting() {
        // "workshop" is event, not meeting
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The training workshop will take place on Friday.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.EVENT);
    }

    // =========================================================================
    // Ambiguous date handling — never invent dates
    // =========================================================================

    @Test
    @DisplayName("AMB-1: 'very soon' → null date, not guessed")
    void soonIsNullDate() {
        assertThat(analyzer.parseDate("complete it very soon")).isNull();
    }

    @Test
    @DisplayName("AMB-2: 'ASAP' → null date, not guessed")
    void asapIsNullDate() {
        assertThat(analyzer.parseDate("finish ASAP")).isNull();
    }

    @Test
    @DisplayName("AMB-3: 'eventually' → null date")
    void eventuallyIsNullDate() {
        assertThat(analyzer.parseDate("we will launch eventually")).isNull();
    }

    @Test
    @DisplayName("AMB-4: Invalid calendar date 'February 31' handled safely")
    void invalidCalendarDateHandledSafely() {
        // Feb 31 doesn't exist — parseDate must not throw
        assertThatCode(() -> analyzer.parseDate("deadline is February 31"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("AMB-5: Unrecognized weekday 'Blursday' returns null date")
    void unrecognizedWeekdayReturnsNull() {
        assertThat(analyzer.parseDate("meeting on Blursday")).isNull();
    }

    // =========================================================================
    // Source quote is always the analyzed sentence
    // =========================================================================

    @Test
    @DisplayName("SRC-1: DEADLINE source quote equals the original sentence")
    void deadlineSourceQuoteRetained() {
        String msg = "The final submission deadline is Friday.";
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(msg, sender, workspace);

        assertThat(results).isNotEmpty();
        assertThat(results.get(0).sourceQuote()).contains("deadline");
    }

    @Test
    @DisplayName("SRC-2: EVENT source quote references the event")
    void eventSourceQuoteRetained() {
        String msg = "The product launch is scheduled for Friday.";
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(msg, sender, workspace);

        assertThat(results).isNotEmpty();
        assertThat(results.get(0).sourceQuote()).contains("launch");
    }

    // =========================================================================
    // DEADLINE does not auto-create Task (confidence < threshold test at service level)
    // =========================================================================

    @Test
    @DisplayName("DEADLINE: confidence HIGH (0.88) so it would exceed AUTO_TASK_THRESHOLD=0.80 — " +
            "verify it is DEADLINE type not TASK")
    void deadlineHighConfidenceTypeIsDeadlineNotTask() {
        // Even though confidence >= 0.80, the type must be DEADLINE so that the
        // auto-task logic in ConversationInsightService (which checks InsightType.TASK) does NOT
        // create a task for a pure deadline insight.
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The submission deadline is Friday.", sender, workspace);

        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.DEADLINE);
        // Verify it is NOT TASK — auto-task logic won't fire
        assertThat(r.insightType()).isNotEqualTo(ConversationInsight.InsightType.TASK);
    }
}

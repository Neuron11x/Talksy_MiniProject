package com.talksy.service.intelligence;

import com.talksy.entity.ConversationInsight;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link RuleBasedConversationAnalyzer}.
 *
 * Uses a fixed clock (2026-10-22 Thursday 10:00 IST) for deterministic date resolution.
 * No database or Spring context required.
 */
@ExtendWith(MockitoExtension.class)
class RuleBasedConversationAnalyzerTest {

    // Fixed reference: Thursday 2026-10-22 in Asia/Kolkata
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate FIXED_DATE = LocalDate.of(2026, 10, 22); // Thursday
    private static final Instant FIXED_INSTANT = FIXED_DATE.atStartOfDay(IST).toInstant();
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, IST);

    @Mock private UserRepository userRepository;
    @Mock private WorkspaceMembershipRepository workspaceMembershipRepository;

    private RuleBasedConversationAnalyzer analyzer;
    private User sender;
    private User alice;
    private Workspace workspace;

    @BeforeEach
    void setUp() {
        analyzer = new RuleBasedConversationAnalyzer(userRepository, workspaceMembershipRepository);
        analyzer.setClock(FIXED_CLOCK);

        sender = new User();
        sender.setId(1L);
        sender.setEmail("bob@example.com");
        sender.setFullName("Bob Smith");

        alice = new User();
        alice.setId(2L);
        alice.setEmail("alice@example.com");
        alice.setFullName("Alice Johnson");

        workspace = new Workspace();
        workspace.setId(10L);
    }

    // =========================================================================
    // 1. Clear actionable task
    // =========================================================================

    @Test
    @DisplayName("1. High-confidence direct address produces a TASK insight")
    void directAddressProducesTask() {
        // Arrange: Alice is a workspace member
        when(userRepository.findAll()).thenReturn(List.of(sender, alice));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);

        // Act
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "Alice, please submit the report by Friday.", sender, workspace);

        // Assert
        assertThat(results).hasSize(1);
        ConversationAnalyzer.AnalysisResult r = results.get(0);
        assertThat(r.insightType()).isEqualTo(ConversationInsight.InsightType.TASK);
        assertThat(r.confidenceScore()).isGreaterThanOrEqualTo(0.85);
        assertThat(r.confidenceLabel()).isEqualTo(ConversationInsight.ConfidenceLabel.HIGH);
        assertThat(r.resolvedAssignee()).isNotNull();
        assertThat(r.resolvedAssignee().getId()).isEqualTo(2L);
    }

    // =========================================================================
    // 2. Explicit deadline parsed correctly
    // =========================================================================

    @Test
    @DisplayName("2. Explicit Friday deadline parsed from 'by Friday' (Thursday ref)")
    void fridayDeadlineParsed() {
        // From Thursday 2026-10-22 → next Friday = 2026-10-23
        LocalDate result = analyzer.parseDate("finish the dashboard by Friday");
        assertThat(result).isEqualTo(LocalDate.of(2026, 10, 23));
    }

    @Test
    @DisplayName("2b. Explicit calendar date parsed (October 28)")
    void calendarDateParsed() {
        LocalDate result = analyzer.parseDate("I will prepare the presentation by October 28.");
        assertThat(result).isEqualTo(LocalDate.of(2026, 10, 28));
    }

    @Test
    @DisplayName("2c. ISO date parsed")
    void isoDateParsed() {
        LocalDate result = analyzer.parseDate("deadline is 2026-11-15");
        assertThat(result).isEqualTo(LocalDate.of(2026, 11, 15));
    }

    @Test
    @DisplayName("2d. Tomorrow resolves correctly from fixed clock")
    void tomorrowResolved() {
        LocalDate result = analyzer.parseDate("Let's meet tomorrow at 3 PM");
        assertThat(result).isEqualTo(FIXED_DATE.plusDays(1));
    }

    @Test
    @DisplayName("2e. Time parsing — '5 PM' → '17:00'")
    void fivePmParsed() {
        String time = analyzer.parseTime("send the report by tomorrow at 5 PM");
        assertThat(time).isEqualTo("17:00");
    }

    @Test
    @DisplayName("2f. Time parsing — '3:30 PM' → '15:30'")
    void halfPastThreePmParsed() {
        String time = analyzer.parseTime("meeting at 3:30 PM");
        assertThat(time).isEqualTo("15:30");
    }

    @Test
    @DisplayName("2g. 24h time '15:30' parsed")
    void twentyFourHourTimeParsed() {
        String time = analyzer.parseTime("standup at 15:30");
        assertThat(time).isEqualTo("15:30");
    }

    // =========================================================================
    // 3. Assignee resolution
    // =========================================================================

    @Test
    @DisplayName("3. Unambiguous assignee resolved when single member matches")
    void assigneeResolvedWhenUnambiguous() {
        when(userRepository.findAll()).thenReturn(List.of(sender, alice));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);

        User resolved = analyzer.resolveAssigneeByFirstName("Alice", workspace);
        assertThat(resolved).isNotNull();
        assertThat(resolved.getEmail()).isEqualTo("alice@example.com");
    }

    // =========================================================================
    // 4. Ambiguous ownership → no assignee invented
    // =========================================================================

    @Test
    @DisplayName("4. Ambiguous name (two Alices) → assignee is null")
    void ambiguousAssigneeNotResolved() {
        User alice2 = new User();
        alice2.setId(3L);
        alice2.setEmail("alice2@example.com");
        alice2.setFullName("Alice Brown");

        when(userRepository.findAll()).thenReturn(List.of(sender, alice, alice2));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(eq(10L), anyLong())).thenReturn(true);

        User resolved = analyzer.resolveAssigneeByFirstName("Alice", workspace);
        assertThat(resolved).isNull();
    }

    // =========================================================================
    // 5. Unknown deadline → unresolved
    // =========================================================================

    @Test
    @DisplayName("5. Vague deadline phrase returns null date")
    void vagueDateReturnsNull() {
        LocalDate result = analyzer.parseDate("soon as possible");
        assertThat(result).isNull();
    }

    // =========================================================================
    // 6. Meeting/event detection
    // =========================================================================

    @Test
    @DisplayName("6. Meeting sentence produces MEETING insight")
    void meetingSentenceDetected() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "The design review meeting is tomorrow at 3 PM.", sender, workspace);

        assertThat(results).isNotEmpty();
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.MEETING);
    }

    // =========================================================================
    // 7. Decision detection
    // =========================================================================

    @Test
    @DisplayName("7. 'We decided' phrase produces DECISION insight with HIGH confidence")
    void decisionDetected() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "We decided to use Spring Boot for the backend.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.DECISION);
        assertThat(results.get(0).confidenceScore()).isGreaterThanOrEqualTo(0.80);
    }

    // =========================================================================
    // 8. Ordinary messages produce no fabricated tasks
    // =========================================================================

    @Test
    @DisplayName("8. Casual message does not produce any insights")
    void casualMessageProducesNoInsights() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "Hey, how's everyone doing today?", sender, workspace);
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("8b. Greeting produces no insights")
    void greetingNoInsights() {
        assertThat(analyzer.analyze("Good morning team!", sender, workspace)).isEmpty();
    }

    // =========================================================================
    // 9. Source quote is retained
    // =========================================================================

    @Test
    @DisplayName("9. Source quote equals the analyzed sentence")
    void sourceQuoteRetained() {
        String message = "We decided to go with MySQL for persistence.";
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(message, sender, workspace);

        assertThat(results).isNotEmpty();
        assertThat(results.get(0).sourceQuote()).contains("MySQL");
    }

    // =========================================================================
    // 10. Date parsing is deterministic under fixed clock
    // =========================================================================

    @Test
    @DisplayName("10. 'next Monday' resolves from Thursday 2026-10-22 → 2026-10-26")
    void nextMondayFromThursday() {
        // From Thursday Oct 22 → next Monday = Oct 26
        LocalDate result = analyzer.parseDate("schedule the demo for next Monday");
        assertThat(result).isEqualTo(LocalDate.of(2026, 10, 26));
    }

    @Test
    @DisplayName("10b. 'today' resolves to the fixed clock date")
    void todayResolvesToFixedDate() {
        LocalDate result = analyzer.parseDate("finish this today");
        assertThat(result).isEqualTo(FIXED_DATE);
    }

    // =========================================================================
    // First-person commitment
    // =========================================================================

    @Test
    @DisplayName("'I will' commitment assigns to sender")
    void iWillAssignsToSender() {
        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(
                "I will finish the dashboard by tomorrow at 5 PM.", sender, workspace);

        assertThat(results).hasSize(1);
        assertThat(results.get(0).insightType()).isEqualTo(ConversationInsight.InsightType.TASK);
        assertThat(results.get(0).resolvedAssignee()).isEqualTo(sender);
        assertThat(results.get(0).date()).isEqualTo(FIXED_DATE.plusDays(1));
        assertThat(results.get(0).time()).isEqualTo("17:00");
    }
}

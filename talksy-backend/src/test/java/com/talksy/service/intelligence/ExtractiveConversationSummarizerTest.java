package com.talksy.service.intelligence;

import com.talksy.entity.User;
import org.junit.jupiter.api.*;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for {@link ExtractiveConversationSummarizer} sentence scoring logic.
 * No database or Spring context is required.
 */
@DisplayName("Extractive Summarizer — Sentence Scoring Unit Tests")
class ExtractiveConversationSummarizerTest {

    // We test scoreMessages() in isolation using the package-visible method.
    // A minimal subclass allows instantiation without repository dependencies.
    private ExtractiveConversationSummarizer summarizer;

    @BeforeEach
    void setUp() {
        // The scoring logic doesn't touch any repositories or the persistence helper
        summarizer = new ExtractiveConversationSummarizer(null, null, null, null, null, null);
    }

    private User user(String name) {
        User u = new User();
        u.setId(1L);
        u.setFullName(name);
        u.setEmail(name.toLowerCase() + "@test.com");
        return u;
    }

    private ExtractiveConversationSummarizer.MessageEntry entry(Long id, String content) {
        return new ExtractiveConversationSummarizer.MessageEntry(id, content, user("Alice"));
    }

    // =========================================================================
    // 1. Decision sentences score highest
    // =========================================================================

    @Test
    @DisplayName("1. Decision sentence outscores a pure greeting")
    void decisionOutscoresGreeting() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "Hey team, great work today!"),
                entry(2L, "We decided to migrate to PostgreSQL by next week.")
        ));

        // Decision sentence must appear first (highest score wins)
        assertThat(results).isNotEmpty();
        assertThat(results.get(0).messageId()).isEqualTo(2L);
    }

    // =========================================================================
    // 2. Deadline sentences score highly
    // =========================================================================

    @Test
    @DisplayName("2. Deadline sentence is included in summary")
    void deadlineSentenceIncluded() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "The submission deadline is October 28 at 5 PM."),
                entry(2L, "Sounds good!")
        ));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).sentence()).containsIgnoringCase("deadline");
    }

    // =========================================================================
    // 3. Pure greetings are excluded
    // =========================================================================

    @Test
    @DisplayName("3. Pure greeting messages are excluded from summary")
    void pureGreetingsExcluded() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "hi"),
                entry(2L, "Good morning!"),
                entry(3L, "Thanks"),
                entry(4L, "ok")
        ));

        assertThat(results).isEmpty();
    }

    // =========================================================================
    // 4. Too-short sentences are excluded
    // =========================================================================

    @Test
    @DisplayName("4. Sentences shorter than 10 characters are excluded")
    void shortSentencesExcluded() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "Done."),
                entry(2L, "Yes."),
                entry(3L, "We decided to go with the new API design for the backend.")
        ));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).sentence()).containsIgnoringCase("decided");
    }

    // =========================================================================
    // 5. Near-duplicate sentences are deduplicated
    // =========================================================================

    @Test
    @DisplayName("5. Duplicate sentences from different messages appear only once")
    void nearDuplicatesDeduplicated() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "We decided to use Spring Boot for the backend."),
                entry(2L, "We decided to use Spring Boot for the backend.")
        ));

        assertThat(results).hasSize(1);
    }

    // =========================================================================
    // 6. Max summary sentences limit respected
    // =========================================================================

    @Test
    @DisplayName("6. Summary contains at most MAX_SUMMARY_SENTENCES results")
    void maxSentenceLimitRespected() {
        List<ExtractiveConversationSummarizer.MessageEntry> entries = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            entries.add(entry((long) i,
                    "We decided to finalize the design by Friday at 3 PM, message " + i + "."));
        }

        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(entries);
        assertThat(results.size()).isLessThanOrEqualTo(ExtractiveConversationSummarizer.MAX_SUMMARY_SENTENCES);
    }

    // =========================================================================
    // 7. First-person commitments are included
    // =========================================================================

    @Test
    @DisplayName("7. 'I will' commitment sentence is included in summary")
    void iWillCommitmentIncluded() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(1L, "I will complete the dashboard by tomorrow."),
                entry(2L, "Okay, sure!")
        ));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).sentence()).containsIgnoringCase("I will");
    }

    // =========================================================================
    // 8. Null/blank content handled safely
    // =========================================================================

    @Test
    @DisplayName("8. Null and blank message content are handled without throwing")
    void nullContentHandledSafely() {
        assertThatCode(() -> summarizer.scoreMessages(List.of(
                entry(1L, null),
                entry(2L, "   "),
                entry(3L, "We decided to launch on Friday.")
        ))).doesNotThrowAnyException();
    }

    // =========================================================================
    // 9. Summary accuracy — top result links to highest-scoring message
    // =========================================================================

    @Test
    @DisplayName("9. Top summary result links to the most informative message ID")
    void topResultLinksToHighestScoringMessage() {
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(100L, "Hi everyone!"),
                entry(101L, "We decided to approve the API contract by Friday at 5 PM."), // high score
                entry(102L, "I will update the documentation.")
        ));

        assertThat(results).isNotEmpty();
        assertThat(results.get(0).messageId()).isEqualTo(101L); // highest scoring
    }

    // =========================================================================
    // 10. Source message reference preserved in ScoredSentence
    // =========================================================================

    @Test
    @DisplayName("10. ScoredSentence retains the original sentence text")
    void sourceSentenceRetained() {
        String original = "We agreed to deliver the MVP by next Monday at 9 AM.";
        List<ExtractiveConversationSummarizer.ScoredSentence> results = summarizer.scoreMessages(List.of(
                entry(42L, original)
        ));

        assertThat(results).hasSize(1);
        assertThat(results.get(0).sentence()).isEqualTo(original);
        assertThat(results.get(0).messageId()).isEqualTo(42L);
    }
}

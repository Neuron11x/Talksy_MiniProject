package com.talksy.service.intelligence;

import com.talksy.entity.ConversationInsight;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;

import java.util.List;

/**
 * Contract for conversation message analyzers.
 *
 * <p>The initial implementation ({@link RuleBasedConversationAnalyzer}) uses deterministic
 * regular-expression patterns and Java date/time utilities — it is NOT a machine-learning
 * model, LLM, or generative AI system.
 *
 * <p>A future implementation could delegate to a local Ollama instance or similar by
 * providing an alternate bean without touching the callers.
 */
public interface ConversationAnalyzer {

    /**
     * Analyzes a single message and returns zero or more insights.
     *
     * <p>Rules:
     * <ul>
     *   <li>The message content is the already-persisted text, not a client-supplied draft.</li>
     *   <li>Never fabricate missing fields (assignee, date) that the text does not mention.</li>
     *   <li>Return an empty list if no actionable content is detected.</li>
     * </ul>
     *
     * @param content    the persisted message text to analyze
     * @param sender     the verified message sender (derived from the database, not the payload)
     * @param workspace  the workspace the message belongs to
     * @return ordered list of detected insights (may be empty, never null)
     */
    List<AnalysisResult> analyze(String content, User sender, Workspace workspace);

    // -------------------------------------------------------------------------
    // Result carrier
    // -------------------------------------------------------------------------

    /**
     * Intermediate result before persistence.  Contains all extracted fields and
     * the suggested insight type, confidence, and optional resolved assignee.
     *
     * <p>The service layer is responsible for persisting these results, creating
     * linked Tasks/Reminders, and enforcing deduplication.
     */
    record AnalysisResult(
            ConversationInsight.InsightType insightType,
            String title,
            String detail,
            String sourceQuote,
            User resolvedAssignee,          // null when unresolvable or ambiguous
            java.time.LocalDate date,       // null when unresolvable
            String time,                    // null when unresolvable — e.g. "17:00" or "3 PM"
            double confidenceScore,         // 0.0–1.0
            ConversationInsight.ConfidenceLabel confidenceLabel
    ) {}
}

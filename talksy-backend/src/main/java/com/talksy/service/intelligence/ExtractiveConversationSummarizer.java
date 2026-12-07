package com.talksy.service.intelligence;

import com.talksy.entity.*;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic extractive summarization for channel and direct-message conversations.
 *
 * <p><strong>This is NOT a generative AI or LLM.</strong> It uses rule-based sentence
 * scoring to select and rank the most informative sentences from a set of persisted
 * messages. No text is invented; every summary statement links back to its source message.
 *
 * <h2>Algorithm</h2>
 * <ol>
 *   <li>Load at most {@value #MAX_MESSAGES} recent messages from the authorised conversation.</li>
 *   <li>For each message sentence, compute a score based on:
 *     <ul>
 *       <li>+2 points — decision keywords ("we decided", "agreed to")</li>
 *       <li>+2 points — deadline keywords ("deadline", "due by", "must be submitted")</li>
 *       <li>+1 point  — action-verb presence (task signal)</li>
 *       <li>+1 point  — date/time reference present</li>
 *       <li>+1 point  — contains a first-person commitment ("I will", "I'll")</li>
 *       <li>-1 point  — greetings / pure social messages (stop-phrase check)</li>
 *     </ul>
 *   </li>
 *   <li>Select up to {@value #MAX_SUMMARY_SENTENCES} unique top-scoring sentences
 *       (minimum score ≥ 1).</li>
 *   <li>Persist each as a SUMMARY-type {@link ConversationInsight} linked to its
 *       source message.</li>
 *   <li>Invalidate (soft-delete by marking DISMISSED) any previously generated summary
 *       for the same scope so the endpoint always returns a fresh result.</li>
 * </ol>
 *
 * <h2>Authorization</h2>
 * Authorization is enforced by the calling service ({@link ConversationInsightQueryService}).
 * This class only accesses repositories — it does not perform auth checks itself.
 */
@Service
public class ExtractiveConversationSummarizer {

    private static final Logger log = LoggerFactory.getLogger(ExtractiveConversationSummarizer.class);

    /** Maximum number of recent messages to analyze per summary request. */
    static final int MAX_MESSAGES = 200;

    /** Maximum number of sentences to include in a summary. */
    static final int MAX_SUMMARY_SENTENCES = 8;

    /** Minimum score for a sentence to qualify for inclusion. */
    static final int MIN_SCORE = 1;

    // Scoring patterns
    private static final Pattern PAT_DECISION = Pattern.compile(
            "\\b(?:we decided|team decided|it was decided|we agreed|agreed to|going with|we chose)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_DEADLINE = Pattern.compile(
            "\\b(?:deadline|due date|due by|due on|must be submitted|cutoff|submission date)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_ACTION = Pattern.compile(
            "\\b(?:finish|complete|submit|send|prepare|deliver|implement|write|create|review|fix|update|deploy|test|build|launch|upload|schedule|confirm|finalize|approve|sign|publish|release)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_DATE_REF = Pattern.compile(
            "\\b(?:today|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|march|april|may|june|july|august|september|october|november|december|\\d{4}-\\d{2}-\\d{2})\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_I_WILL = Pattern.compile(
            "\\bI(?:'ll| will)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAT_GREETING = Pattern.compile(
            "^(?:hi|hey|hello|good morning|good afternoon|good evening|thanks|thank you|ok|okay|sure|great|awesome|sounds good|lgtm)[\\s!.,]*$",
            Pattern.CASE_INSENSITIVE);

    private final ChannelMessageRepository channelMessageRepository;
    private final DirectMessageRepository directMessageRepository;
    private final DirectConversationRepository directConversationRepository;
    private final ConversationInsightRepository insightRepository;
    private final WorkspaceRepository workspaceRepository;
    private final InsightPersistenceHelper persistenceHelper;

    public ExtractiveConversationSummarizer(ChannelMessageRepository channelMessageRepository,
                                            DirectMessageRepository directMessageRepository,
                                            DirectConversationRepository directConversationRepository,
                                            ConversationInsightRepository insightRepository,
                                            WorkspaceRepository workspaceRepository,
                                            InsightPersistenceHelper persistenceHelper) {
        this.channelMessageRepository = channelMessageRepository;
        this.directMessageRepository = directMessageRepository;
        this.directConversationRepository = directConversationRepository;
        this.insightRepository = insightRepository;
        this.workspaceRepository = workspaceRepository;
        this.persistenceHelper = persistenceHelper;
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Generate or refresh an extractive summary for a channel.
     *
     * @param workspaceId the workspace that owns the channel
     * @param channelId   the channel to summarize
     * @return list of newly persisted SUMMARY insights, newest first
     */
    @Transactional
    public List<ConversationInsight> summarizeChannel(Long workspaceId, Long channelId) {
        // Load recent messages (newest-first, then reverse for chronological scoring)
        List<ChannelMessage> messages = channelMessageRepository
                .findPageByChannelId(channelId,
                        org.springframework.data.domain.PageRequest.of(0, MAX_MESSAGES))
                .getContent();

        if (messages.isEmpty()) return List.of();

        Workspace workspace = workspaceRepository.findById(workspaceId).orElseThrow();

        // Invalidate old channel summaries
        invalidateOldChannelSummaries(workspaceId, channelId);

        // Score and select sentences
        List<ScoredSentence> topSentences = scoreMessages(messages.stream()
                .map(m -> new MessageEntry(m.getId(), m.getContent(), m.getSender()))
                .toList());

        return persistSummaryInsights(topSentences, workspace,
                ConversationInsight.SourceType.CHANNEL_MESSAGE, channelId, null, messages.size());
    }

    /**
     * Generate or refresh an extractive summary for a direct conversation.
     *
     * @param conversationId the direct conversation to summarize
     * @return list of newly persisted SUMMARY insights, newest first
     */
    @Transactional
    public List<ConversationInsight> summarizeConversation(Long conversationId) {
        List<DirectMessage> messages = directMessageRepository
                .findPageByConversationId(conversationId,
                        org.springframework.data.domain.PageRequest.of(0, MAX_MESSAGES))
                .getContent();

        if (messages.isEmpty()) return List.of();

        // Load workspace via DirectConversationRepository to avoid lazy-proxy issues
        Workspace workspace = directConversationRepository.findById(conversationId)
                .map(dc -> dc.getWorkspace())
                .orElseThrow(() -> new com.talksy.exception.ResourceNotFoundException("DirectConversation", "id", conversationId));

        // Invalidate old summaries
        invalidateOldDmSummaries(conversationId);

        List<ScoredSentence> topSentences = scoreMessages(messages.stream()
                .map(m -> new MessageEntry(m.getId(), m.getContent(), m.getSender()))
                .toList());

        return persistSummaryInsights(topSentences, workspace,
                ConversationInsight.SourceType.DIRECT_MESSAGE, null, conversationId, messages.size());
    }

    // =========================================================================
    // Scoring
    // =========================================================================

    /**
     * Scores individual sentences across all provided messages and returns
     * up to {@value #MAX_SUMMARY_SENTENCES} with the highest scores.
     */
    List<ScoredSentence> scoreMessages(List<MessageEntry> messages) {
        List<ScoredSentence> candidates = new ArrayList<>();
        Set<String> seenNormalized = new HashSet<>(); // dedup near-identical sentences

        for (MessageEntry entry : messages) {
            if (entry.content() == null || entry.content().isBlank()) continue;

            String[] sentences = entry.content().trim().split("(?<=[.!?])\\s+");
            for (String sentence : sentences) {
                String trimmed = sentence.trim();
                if (trimmed.length() < 10) continue; // too short to be informative

                // Deduplicate near-identical sentences (lowercase, no punctuation)
                String normalized = trimmed.toLowerCase().replaceAll("[^a-z0-9\\s]", "").trim();
                if (seenNormalized.contains(normalized)) continue;
                seenNormalized.add(normalized);

                // Skip pure greetings
                if (PAT_GREETING.matcher(trimmed).matches()) continue;

                int score = scoreSentence(trimmed);
                if (score >= MIN_SCORE) {
                    candidates.add(new ScoredSentence(entry.messageId(), trimmed, entry.sender(), score));
                }
            }
        }

        // Sort by score descending, then take top N
        return candidates.stream()
                .sorted(Comparator.comparingInt(ScoredSentence::score).reversed())
                .limit(MAX_SUMMARY_SENTENCES)
                .toList();
    }

    private int scoreSentence(String sentence) {
        int score = 0;
        if (PAT_DECISION.matcher(sentence).find()) score += 2;
        if (PAT_DEADLINE.matcher(sentence).find()) score += 2;
        if (PAT_ACTION.matcher(sentence).find())   score += 1;
        if (PAT_DATE_REF.matcher(sentence).find()) score += 1;
        if (PAT_I_WILL.matcher(sentence).find())   score += 1;
        return score;
    }

    // =========================================================================
    // Persistence
    // =========================================================================

    private List<ConversationInsight> persistSummaryInsights(
            List<ScoredSentence> sentences, Workspace workspace,
            ConversationInsight.SourceType sourceType,
            Long channelId, Long conversationId, int totalMessages) {

        List<ConversationInsight> saved = new ArrayList<>();
        int rank = 1;
        for (ScoredSentence ss : sentences) {
            ConversationInsight ci = new ConversationInsight();
            ci.setWorkspace(workspace);
            ci.setInsightType(ConversationInsight.InsightType.SUMMARY);
            ci.setTitle(truncate("[Summary] " + ss.sentence(), 490));
            ci.setDetail("Score: " + ss.score() + " | Source message ID: " + ss.messageId()
                    + " | Rank: " + rank + " of " + sentences.size());
            ci.setSourceQuote(ss.sentence());
            ci.setSourceType(sourceType);
            ci.setConfidenceScore(BigDecimal.valueOf(0.90)); // extractive, not invented
            ci.setConfidenceLabel(ConversationInsight.ConfidenceLabel.HIGH);
            ci.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);
            ci.setSummarySourceCount(totalMessages);

            // Link to source message
            if (sourceType == ConversationInsight.SourceType.CHANNEL_MESSAGE) {
                channelMessageRepository.findById(ss.messageId())
                        .ifPresent(ci::setSourceChannelMessage);
            } else {
                directMessageRepository.findById(ss.messageId())
                        .ifPresent(ci::setSourceDmMessage);
            }

            // Fingerprint: summary_rank + scope + sentence hash
            String fpBase = "SUMMARY|" + sourceType.name() + "|"
                    + (channelId != null ? "ch:" + channelId : "dm:" + conversationId)
                    + "|rank:" + rank + "|" + ss.sentence().trim().toLowerCase();
            ci.setContentFingerprint(sha256(fpBase));

            try {
                // Use InsightPersistenceHelper (a separate Spring bean) so that
                // REQUIRES_NEW propagation is honoured via Spring's proxy.
                // A duplicate fingerprint only rolls back this row's sub-transaction.
                ConversationInsight persisted = persistenceHelper.saveAndFlush(ci);
                if (persisted != null) {
                    saved.add(persisted);
                } else {
                    log.warn("Duplicate summary fingerprint at rank {} — skipping", rank);
                }
            } catch (Exception e) {
                log.warn("Unexpected error persisting summary at rank {}: {}", rank, e.getMessage());
            }
            rank++;
        }
        log.debug("Persisted {} SUMMARY insights from {} messages", saved.size(), totalMessages);
        return saved;
    }

    // =========================================================================
    // Invalidation
    // =========================================================================

    /**
     * Marks previously generated SUMMARY insights for a channel as DISMISSED
     * so the query always returns only the latest run.
     */
    private void invalidateOldChannelSummaries(Long workspaceId, Long channelId) {
        List<ConversationInsight> old = insightRepository.findSummariesByChannelId(channelId);
        old.forEach(ci -> ci.setReviewStatus(ConversationInsight.ReviewStatus.DISMISSED));
        if (!old.isEmpty()) {
            insightRepository.saveAll(old);
            log.debug("Invalidated {} old channel summaries for channel {}", old.size(), channelId);
        }
    }

    private void invalidateOldDmSummaries(Long conversationId) {
        List<ConversationInsight> old = insightRepository.findSummariesByConversationId(conversationId);
        old.forEach(ci -> ci.setReviewStatus(ConversationInsight.ReviewStatus.DISMISSED));
        if (!old.isEmpty()) {
            insightRepository.saveAll(old);
            log.debug("Invalidated {} old DM summaries for conversation {}", old.size(), conversationId);
        }
    }

    // =========================================================================
    // Internal records
    // =========================================================================

    /** Minimal message projection for scoring (avoids loading full JPA graph). */
    record MessageEntry(Long messageId, String content, User sender) {}

    /** A sentence with its computed score and source reference. */
    record ScoredSentence(Long messageId, String sentence, User sender, int score) {}

    // =========================================================================
    // Helpers
    // =========================================================================

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }
}

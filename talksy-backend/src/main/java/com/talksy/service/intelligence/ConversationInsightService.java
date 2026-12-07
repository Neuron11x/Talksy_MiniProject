package com.talksy.service.intelligence;

import com.talksy.dto.CreateReminderRequest;
import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.service.ReminderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HexFormat;
import java.util.List;

/**
 * Orchestrates post-persistence message analysis.
 *
 * <p>Responsibilities:
 * <ol>
 *   <li>Accept a fully-committed message and compute a deduplication fingerprint.</li>
 *   <li>Skip silently if a matching fingerprint exists (idempotency guard).</li>
 *   <li>Invoke {@link ConversationAnalyzer} to extract insights.</li>
 *   <li>For HIGH-confidence TASK insights, persist a linked {@link Task}.</li>
 *   <li>When a task with a resolved date/time and owner is created, also persist a {@link com.talksy.entity.Reminder}.</li>
 *   <li>Persist all {@link ConversationInsight} rows and mark the source message as processed.</li>
 *   <li>Broadcast a STOMP event after successful persistence.</li>
 * </ol>
 *
 * <p>This method runs asynchronously so chat sessions are never blocked by analysis.
 * A failure logs the error but does NOT mark the message as processed — a retry
 * will re-attempt the next time the same message is encountered (e.g. background sweep).
 */
@Service
public class ConversationInsightService {

    private static final Logger log = LoggerFactory.getLogger(ConversationInsightService.class);

    /** Confidence threshold above which a TASK insight automatically creates a Task entity. */
    static final double AUTO_TASK_THRESHOLD = 0.80;

    /** Confidence threshold above which a MEETING insight triggers a Reminder (if date+owner resolved). */
    static final double AUTO_REMINDER_THRESHOLD = 0.80;

    private final ConversationAnalyzer analyzer;
    private final ConversationInsightRepository insightRepository;
    private final ChannelMessageRepository channelMessageRepository;
    private final DirectMessageRepository directMessageRepository;
    private final TaskRepository taskRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final ReminderService reminderService;
    private final SimpMessagingTemplate messagingTemplate;
    private final InsightPersistenceHelper persistenceHelper;
    private final ContextualActionExtractionService contextualActionExtractionService;

    public ConversationInsightService(
            ConversationAnalyzer analyzer,
            ConversationInsightRepository insightRepository,
            ChannelMessageRepository channelMessageRepository,
            DirectMessageRepository directMessageRepository,
            TaskRepository taskRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            DirectConversationMembershipRepository dmMembershipRepository,
            ReminderService reminderService,
            SimpMessagingTemplate messagingTemplate,
            InsightPersistenceHelper persistenceHelper,
            ContextualActionExtractionService contextualActionExtractionService) {
        this.analyzer = analyzer;
        this.insightRepository = insightRepository;
        this.channelMessageRepository = channelMessageRepository;
        this.directMessageRepository = directMessageRepository;
        this.taskRepository = taskRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.reminderService = reminderService;
        this.messagingTemplate = messagingTemplate;
        this.persistenceHelper = persistenceHelper;
        this.contextualActionExtractionService = contextualActionExtractionService;
    }

    // =========================================================================
    // Public API called from ChannelService / DirectConversationService
    // =========================================================================

    /**
     * Asynchronously analyze a {@link ChannelMessage} that has just been committed.
     * Does nothing if already processed or a duplicate fingerprint exists.
     */
    @Async
    @Transactional
    public void analyzeChannelMessageAsync(Long channelMessageId) {
        try {
            processChannelMessage(channelMessageId);
        } catch (Exception e) {
            log.error("Intelligence analysis failed for channel message {}: {}", channelMessageId, e.getMessage(), e);
            // Intentionally do NOT mark as processed — allows safe retry.
        }
    }

    /**
     * Asynchronously analyze a {@link DirectMessage} that has just been committed.
     */
    @Async
    @Transactional
    public void analyzeDirectMessageAsync(Long directMessageId) {
        try {
            processDirectMessage(directMessageId);
        } catch (Exception e) {
            log.error("Intelligence analysis failed for DM {}: {}", directMessageId, e.getMessage(), e);
        }
    }

    // =========================================================================
    // Internal processing — package-visible for integration tests
    // =========================================================================

    /**
     * Fingerprint is per-insight (message + type) so multiple insight types from the same
     * message each get a unique fingerprint and can coexist in the DB.
     *
     * <p>Each insight is persisted in its own sub-transaction via {@link InsightPersistenceHelper}
     * ({@code REQUIRES_NEW}). A {@link org.springframework.dao.DataIntegrityViolationException}
     * caused by a concurrent duplicate-fingerprint insert is therefore fully contained within
     * the helper's sub-transaction and does NOT poison the outer transaction or mark it
     * rollback-only. This eliminates the need for {@code noRollbackFor} or
     * {@code entityManager.clear()} on the outer method.
     *
     * <p>Task and Reminder creation is deferred to after a successful insight save, so a
     * duplicate-fingerprint rejection does not leave orphaned Task or Reminder rows.
     */
    @Transactional
    void processChannelMessage(Long channelMessageId) {
        ChannelMessage msg = channelMessageRepository.findById(channelMessageId).orElse(null);
        if (msg == null) return;

        // Already processed guard
        if (Boolean.TRUE.equals(msg.getIsAiProcessed())) {
            log.debug("Channel message {} already processed — skipping", channelMessageId);
            return;
        }

        Workspace workspace = msg.getChannel().getWorkspace();

        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(msg.getContent(), msg.getSender(), workspace);
        ConversationInsight primaryInsight = null;

        for (ConversationAnalyzer.AnalysisResult result : results) {
            // Fingerprint includes insight type so TASK + EVENT from the same message are distinct rows.
            String fingerprint = fingerprint(msg.getContent(), "CHANNEL", workspace.getId(),
                    channelMessageId, result.insightType().name());

            // Pre-check: skip if this exact insight was already persisted (idempotency).
            if (insightRepository.existsByWorkspaceIdAndContentFingerprint(workspace.getId(), fingerprint)) {
                log.debug("Duplicate fingerprint for channel message {} type {} — skipping", channelMessageId, result.insightType());
                continue;
            }

            ConversationInsight insight = buildChannelInsight(result, msg, workspace, fingerprint);

            // Approval-first Smart Action Extraction: do NOT auto-create Tasks or Reminders on chat detection.
            // Delegate to helper so each insight is saved in its own REQUIRES_NEW sub-transaction.
            ConversationInsight saved;
            try {
                saved = persistenceHelper.saveInsightWithTask(insight, null);
            } catch (DataIntegrityViolationException e) {
                String errorMsg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
                if (errorMsg.contains("fingerprint") || errorMsg.contains("duplicate") || errorMsg.contains("uq_") || errorMsg.contains("key")) {
                    log.warn("Concurrent duplicate for channel message {} type {} — skipped", channelMessageId, result.insightType());
                    continue;
                }
                throw e;
            }

            if (primaryInsight == null) {
                primaryInsight = saved;
            }

            broadcastChannelInsight(saved, workspace.getId(), msg.getChannel().getId());
            log.debug("Saved insight {} ({}) for channel message {}", saved.getId(), result.insightType(), channelMessageId);
        }

        // Always invoke unified contextual action extraction (handles multi-turn context & pending suggestions)
        contextualActionExtractionService.extractFromChannelMessage(msg, primaryInsight);

        markChannelMessageProcessed(msg);
    }

    @Transactional
    void processDirectMessage(Long dmId) {
        DirectMessage msg = directMessageRepository.findById(dmId).orElse(null);
        if (msg == null) return;

        if (Boolean.TRUE.equals(msg.getIsAiProcessed())) {
            log.debug("DM {} already processed — skipping", dmId);
            return;
        }

        Workspace workspace = msg.getConversation().getWorkspace();

        List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(msg.getContent(), msg.getSender(), workspace);
        ConversationInsight primaryInsight = null;

        for (ConversationAnalyzer.AnalysisResult result : results) {
            String fingerprint = fingerprint(msg.getContent(), "DM", workspace.getId(),
                    dmId, result.insightType().name());

            if (insightRepository.existsByWorkspaceIdAndContentFingerprint(workspace.getId(), fingerprint)) {
                log.debug("Duplicate fingerprint for DM {} type {} — skipping", dmId, result.insightType());
                continue;
            }

            ConversationInsight insight = buildDmInsight(result, msg, workspace, fingerprint);

            ConversationInsight saved;
            try {
                saved = persistenceHelper.saveInsightWithTask(insight, null);
            } catch (DataIntegrityViolationException e) {
                String errorMsg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
                if (errorMsg.contains("fingerprint") || errorMsg.contains("duplicate") || errorMsg.contains("uq_") || errorMsg.contains("key")) {
                    log.warn("Concurrent duplicate for DM {} type {} — skipped", dmId, result.insightType());
                    continue;
                }
                throw e;
            }

            if (primaryInsight == null) {
                primaryInsight = saved;
            }

            broadcastDmInsight(saved, msg.getConversation().getId());
            log.debug("Saved insight {} ({}) for DM {}", saved.getId(), result.insightType(), dmId);
        }

        // Always invoke unified contextual action extraction (handles multi-turn context & pending suggestions)
        contextualActionExtractionService.extractFromDirectMessage(msg, primaryInsight);

        markDmProcessed(msg);
    }

    // =========================================================================
    // Build Task (persisted inside helper's transaction)
    // =========================================================================

    private Task buildTask(ConversationAnalyzer.AnalysisResult result, User sender,
                           Workspace workspace, ChannelMessage channelMsg, DirectMessage dmMsg) {
        Task task = new Task();
        task.setWorkspace(workspace);
        task.setCreator(sender);
        task.setTitle(result.title());
        task.setDescription(result.detail());
        task.setStatus("PENDING");
        task.setPriority("MEDIUM");
        task.setSource("AI");
        task.setSourceQuote(result.sourceQuote());
        task.setSourceAuthorName(sender.getFullName());

        // Assignee validation: must be a workspace member
        if (result.resolvedAssignee() != null) {
            User candidate = result.resolvedAssignee();
            if (workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspace.getId(), candidate.getId())) {
                task.setAssignee(candidate);
            }
        }

        if (result.date() != null) task.setDueDate(result.date());
        if (result.time() != null) task.setDueTime(result.time());

        if (channelMsg != null) {
            task.setSourceMessage(channelMsg);
            task.setSourceChannelName(channelMsg.getChannel().getName());
        }
        if (dmMsg != null) {
            task.setSourceDmMessage(dmMsg);
        }

        return task;
    }

    // =========================================================================
    // Auto-create Reminder for meetings
    // =========================================================================

    private void autoCreateMeetingReminder(ConversationAnalyzer.AnalysisResult result, User owner,
                                           ConversationInsight insight) {
        try {
            LocalTime lt = LocalTime.parse(result.time(),
                    java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
            LocalDateTime remindAt = LocalDateTime.of(result.date(), lt);

            CreateReminderRequest req = new CreateReminderRequest();
            req.setTitle("Meeting: " + result.title());
            req.setRemindAt(remindAt);
            if (insight.getLinkedTask() != null) {
                req.setTaskId(insight.getLinkedTask().getId());
            }

            var reminderDto = reminderService.createReminder(req, owner);
            log.debug("Auto-created reminder {} for meeting insight", reminderDto.getId());
        } catch (Exception e) {
            log.warn("Could not auto-create reminder for meeting insight: {}", e.getMessage());
        }
    }

    // =========================================================================
    // Insight builders
    // =========================================================================

    private ConversationInsight buildChannelInsight(ConversationAnalyzer.AnalysisResult r,
                                                    ChannelMessage msg, Workspace workspace,
                                                    String fingerprint) {
        ConversationInsight ci = new ConversationInsight();
        ci.setWorkspace(workspace);
        ci.setInsightType(r.insightType());
        ci.setTitle(r.title());
        ci.setDetail(r.detail());
        ci.setSourceQuote(r.sourceQuote());
        ci.setAssignee(r.resolvedAssignee());
        ci.setEventDate(r.date());
        ci.setEventTime(r.time());
        ci.setConfidenceScore(BigDecimal.valueOf(r.confidenceScore()));
        ci.setConfidenceLabel(r.confidenceLabel());
        ci.setSourceType(ConversationInsight.SourceType.CHANNEL_MESSAGE);
        ci.setSourceChannelMessage(msg);
        ci.setContentFingerprint(fingerprint);
        ci.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);
        return ci;
    }

    private ConversationInsight buildDmInsight(ConversationAnalyzer.AnalysisResult r,
                                               DirectMessage msg, Workspace workspace,
                                               String fingerprint) {
        ConversationInsight ci = new ConversationInsight();
        ci.setWorkspace(workspace);
        ci.setInsightType(r.insightType());
        ci.setTitle(r.title());
        ci.setDetail(r.detail());
        ci.setSourceQuote(r.sourceQuote());
        ci.setAssignee(r.resolvedAssignee());
        ci.setEventDate(r.date());
        ci.setEventTime(r.time());
        ci.setConfidenceScore(BigDecimal.valueOf(r.confidenceScore()));
        ci.setConfidenceLabel(r.confidenceLabel());
        ci.setSourceType(ConversationInsight.SourceType.DIRECT_MESSAGE);
        ci.setSourceDmMessage(msg);
        ci.setContentFingerprint(fingerprint);
        ci.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);
        return ci;
    }

    // =========================================================================
    // Mark processed
    // =========================================================================

    private void markChannelMessageProcessed(ChannelMessage msg) {
        msg.setIsAiProcessed(true);
        channelMessageRepository.save(msg);
    }

    private void markDmProcessed(DirectMessage msg) {
        msg.setIsAiProcessed(true);
        directMessageRepository.save(msg);
    }

    // =========================================================================
    // STOMP broadcast
    // =========================================================================

    private void broadcastChannelInsight(ConversationInsight insight, Long workspaceId, Long channelId) {
        String dest = "/topic/workspaces/" + workspaceId + "/channels/" + channelId + "/insights";
        messagingTemplate.convertAndSend(dest, toEventPayload(insight));
    }

    /**
     * Delivers a DM insight event to each verified conversation participant.
     *
     * <p>Uses {@code convertAndSendToUser} which routes to the Spring per-user
     * destination {@code /user/{email}/queue/dm/{conversationId}/insights}.
     * The client subscribes to {@code /user/queue/dm/{conversationId}/insights};
     * Spring's UserDestinationMessageHandler resolves the session from the
     * authenticated principal (email).
     *
     * <p>Recipients are read from persisted membership — never from client input.
     */
    private void broadcastDmInsight(ConversationInsight insight, Long conversationId) {
        String userDest = "/queue/dm/" + conversationId + "/insights";
        java.util.Map<String, Object> payload = toEventPayload(insight);

        List<DirectConversationMembership> members =
                dmMembershipRepository.findByConversationIdWithUser(conversationId);

        if (members.isEmpty()) {
            log.warn("broadcastDmInsight: no members found for conversation {}", conversationId);
            return;
        }

        for (DirectConversationMembership membership : members) {
            String recipientEmail = membership.getUser().getEmail();
            try {
                messagingTemplate.convertAndSendToUser(recipientEmail, userDest, payload);
                log.debug("DM insight {} sent to user {} (conversation {})",
                        insight.getId(), recipientEmail, conversationId);
            } catch (Exception e) {
                log.warn("Failed to send DM insight to {}: {}", recipientEmail, e.getMessage());
            }
        }
    }

    private java.util.Map<String, Object> toEventPayload(ConversationInsight insight) {
        return java.util.Map.of(
                "insightId",       insight.getId(),
                "insightType",     insight.getInsightType().name(),
                "title",           insight.getTitle(),
                "confidenceLabel", insight.getConfidenceLabel().name(),
                "confidenceScore", insight.getConfidenceScore(),
                "sourceType",      insight.getSourceType().name(),
                "reviewStatus",    insight.getReviewStatus().name()
        );
    }

    // =========================================================================
    // Fingerprint
    // =========================================================================

    static String fingerprint(String content, String sourceType, Long workspaceId, Long messageId) {
        // Backward-compat overload used by tests and the old message-level dedup guard.
        return fingerprint(content, sourceType, workspaceId, messageId, "");
    }

    static String fingerprint(String content, String sourceType, Long workspaceId, Long messageId,
                              String insightType) {
        // Format: sha256(workspaceId|sourceType|messageId|insightType|normalised-content)
        // insightType ensures TASK and EVENT from the same message produce different fingerprints
        // and can coexist as separate rows in conversation_insights.
        String raw = workspaceId + "|" + sourceType + "|" + messageId + "|" + insightType + "|"
                + (content == null ? "" : content.trim().toLowerCase());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return String.valueOf(raw.hashCode()); // fallback, should not happen
        }
    }
}

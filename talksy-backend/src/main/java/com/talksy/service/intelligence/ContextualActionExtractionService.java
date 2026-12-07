package com.talksy.service.intelligence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.entity.*;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified contextual Smart Action Extraction pipeline for Talksy conversations
 * (Channels and Direct Messages).
 *
 * <p>Uses recent message context to:
 * <ul>
 *   <li>Detect actionable TASK commitments (assigned, self-committed, or unassigned team work)</li>
 *   <li>Detect MEETING proposals and multi-turn scheduling confirmations/participants</li>
 *   <li>Flag incomplete proposals as NEEDS_DETAILS with missingFields and clarificationPrompt</li>
 *   <li>Update open multi-turn suggestions cleanly instead of creating duplicates</li>
 *   <li>Filter out casual chatter, hypothetical statements, historical completions, and questions</li>
 *   <li>Never auto-create permanent Tasks or Meetings without explicit user approval</li>
 * </ul>
 */
@Service
public class ContextualActionExtractionService {

    private static final Logger log = LoggerFactory.getLogger(ContextualActionExtractionService.class);
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");
    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";
    private static final int CONTEXT_WINDOW_SIZE = 15;

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${groq.model:openai/gpt-oss-20b}")
    private String groqModel;

    private final ActionSuggestionRepository actionSuggestionRepository;
    private final ChannelMessageRepository channelMessageRepository;
    private final DirectMessageRepository directMessageRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final RuleBasedConversationAnalyzer ruleAnalyzer;
    private final ActionSuggestionMapper mapper;
    private final InsightPersistenceHelper persistenceHelper;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    // -------------------------------------------------------------------------
    // Patterns for deterministic contextual analysis
    // -------------------------------------------------------------------------

    private static final Pattern PAT_CASUAL_GREETING = Pattern.compile(
            "^(?:hi|hello|hey|yo|sup|good morning|good afternoon|good evening|lol|haha|hahaha|thanks|thank you|thx|ty|np|cool|nice|great|awesome|ok|okay)[!?.\\s]*$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_SMALL_TALK = Pattern.compile(
            "\\b(?:how was your|how was the weekend|anyone want coffee|anyone had lunch|happy friday|have a great weekend|good night|see you guys)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_HISTORICAL_COMPLETED = Pattern.compile(
            "\\b(?:i finished|we finished|already finished|already completed|already updated|already fixed|already deployed|already done|just finished|just wrapped up|have finished|has been completed|we shipped|done updating)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_HYPOTHETICAL = Pattern.compile(
            "\\b(?:what if|maybe someday|maybe we could|would be nice|just wondering|could possibly|might someday|perhaps one day|if we ever|hypothetically)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_STATUS_QUESTION = Pattern.compile(
            "^(?:did someone|has anyone|have you|where is|when was|is the|are we|who is|why did|what is)\\b.*\\?$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_MEETING_PROPOSAL = Pattern.compile(
            "\\b(?:schedule\\s+(?:a\\s+|an\\s+)?(?:[A-Za-z0-9_-]+\\s+)?(?:meeting|call|sync|session|standup|review)|" +
            "set\\s+up\\s+(?:a\\s+|an\\s+)?(?:[A-Za-z0-9_-]+\\s+)?(?:meeting|call|sync|review|session)|" +
            "let'?s\\s+(?:schedule|meet|do\\s+(?:a\\s+)?(?:meeting|call|sync|session|review)|have\\s+(?:a\\s+|an\\s+)?(?:meeting|call|sync|design review|architecture review|standup|session)|review\\s+(?:it|this|that)\\s+(?:today|tomorrow|on|at|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|sync\\s+up|hop\\s+on\\s+a\\s+call)|" +
            "can\\s+we\\s+(?:meet|schedule|have\\s+(?:a\\s+|an\\s+)?(?:meeting|call|sync|session))|" +
            "meeting\\s+(?:about|on|for|regarding)|" +
            "(?:design|architecture|sprint|code)\\s+review\\s+(?:today|tomorrow|on|at|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|" +
            "standup\\s+(?:today|tomorrow|on|at))\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_MEETING_ABOUT = Pattern.compile(
            "\\b(?:meeting|call|sync|session|standup|review)\\s+(?:about|on|for|regarding)\\s+(.+?)(?:\\s+(?:today|tomorrow|on|at|this|next|by)\\b|[?.!]|$)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_AVAILABILITY_CONFIRM = Pattern.compile(
            "\\b(?:i'?m available(?:\\s+too)?|i\\s+am\\s+available(?:\\s+too)?|count me in|works for me|that works|sounds good|yes,?\\s+that works|i can make it|i'?ll join|i will join|good for me|available too)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_TASK_CONFIRM = Pattern.compile(
            "\\b(?:yes|sure|ok|okay|got it|will do|on it|sounds good)\\b.*\\b(?:i'?ll|i will|i can|finish|complete|handle|do|take care of)\\b|" +
            "^(?:i'?ll|i will|i can)\\s+(?:finish|complete|handle|do|take care of)\\s+(?:it|that|this)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_DIRECT_TASK_ASSIGN = Pattern.compile(
            "^(?:hey\\s+|hi\\s+)?@?([A-Za-z][A-Za-z0-9_.-]{1,30})(?:[,:\\s]+(?:can you|could you|would you|please|kindly|need you to)|,\\s+)\\s*(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_EXPLICIT_TASK_PHRASE = Pattern.compile(
            "^(?:hey\\s+|hi\\s+)?@?([A-Za-z][A-Za-z0-9_.-]{1,30})(?:'s|\\s+urs|\\s+your|[,:\\s]+(?:your|ur|urs))\\s+(?:task|job|responsibility|duty|action\\s+item)\\s+(?:is\\s+(?:to\\s+)?|will\\s+be\\s+(?:to\\s+)?)?(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_MEETING_RESCHEDULE = Pattern.compile(
            "\\b(?:change|move|reschedule|update|shift|push)\\s+(?:the\\s+)?(?:existing\\s+)?(?:meeting|call|sync|review|standup)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_NAMED_OBLIGATION = Pattern.compile(
            "^@?([A-Za-z][A-Za-z0-9_.-]{1,30})\\s+(?:needs? to|should|will|must|has to)\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_SELF_COMMITMENT = Pattern.compile(
            "^\\s*(?:i'?ll|i\\s+will|i\\s+can|i'?m\\s+going\\s+to|let\\s+me)\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_UNASSIGNED_TASK = Pattern.compile(
            "^\\s*(?:someone\\s+(?:needs?\\s+to|should|must|has\\s+to)|somebody\\s+(?:needs?\\s+to|should|must)|we\\s+(?:need\\s+to|should|must)|team\\s+(?:needs?\\s+to|should|must)|please\\s+make\\s+sure\\s+(?:someone|we))\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_ACTION_VERB = Pattern.compile(
            "\\b(?:complete|finish|prepare|create|write|update|review|deploy|fix|investigate|share|send|submit|deliver|implement|build|document|configure|test|verify|clean\\s+up|rotate|check|publish|draft|upload|audit|refactor|migrate|resolve|handle|make|add|remove|design|finalize|ship)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_TIME_RANGE = Pattern.compile(
            "\\bfrom\\s+(\\d{1,2}(?::\\d{2})?\\s*(?:[AP]M)?)\\s+(?:to|-)\\s+(\\d{1,2}(?::\\d{2})?\\s*(?:[AP]M)?)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_TRAILING_TEMPORAL = Pattern.compile(
            "\\s+(?:by|before|on|at|for|this|next)\\s+(?:(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|today|tomorrow|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{1,2}|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}/\\d{1,2}/\\d{4})(?:\\s+(?:morning|afternoon|evening|night|at\\s+\\d{1,2}(?::\\d{2})?\\s*(?:[ap]m)?))?|\\d{1,2}(?::\\d{2})?\\s*(?:[ap]m))$",
            Pattern.CASE_INSENSITIVE);

    public ContextualActionExtractionService(
            ActionSuggestionRepository actionSuggestionRepository,
            ChannelMessageRepository channelMessageRepository,
            DirectMessageRepository directMessageRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            RuleBasedConversationAnalyzer ruleAnalyzer,
            ActionSuggestionMapper mapper,
            InsightPersistenceHelper persistenceHelper,
            ObjectMapper objectMapper) {
        this.actionSuggestionRepository = actionSuggestionRepository;
        this.channelMessageRepository = channelMessageRepository;
        this.directMessageRepository = directMessageRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.ruleAnalyzer = ruleAnalyzer;
        this.mapper = mapper;
        this.persistenceHelper = persistenceHelper;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(8000);
        this.restTemplate = new RestTemplate(factory);
    }

    @Transactional
    public List<ActionSuggestion> extractFromChannelMessage(ChannelMessage msg, ConversationInsight primaryInsight) {
        if (msg == null || msg.getChannel() == null || msg.getChannel().getWorkspace() == null) {
            return List.of();
        }
        Workspace workspace = msg.getChannel().getWorkspace();
        List<ChannelMessage> window = new ArrayList<>(
                channelMessageRepository.findPageByChannelId(msg.getChannel().getId(), PageRequest.of(0, CONTEXT_WINDOW_SIZE))
                        .getContent());
        Collections.reverse(window);
        if (window.stream().noneMatch(m -> Objects.equals(m.getId(), msg.getId()))) {
            window.add(msg);
        }

        List<ContextTurn> turns = window.stream()
                .map(m -> new ContextTurn(m.getId(), m.getSender(), m.getContent(), m.getCreatedAt()))
                .toList();

        List<ActionSuggestion> openMeetings = actionSuggestionRepository.findOpenByChannelIdAndActionType(
                msg.getChannel().getId(), ActionSuggestion.ActionType.MEETING);
        List<ActionSuggestion> openTasks = actionSuggestionRepository.findOpenByChannelIdAndActionType(
                msg.getChannel().getId(), ActionSuggestion.ActionType.TASK);

        return processTurns(
                workspace,
                ActionSuggestion.SourceType.CHANNEL_MESSAGE,
                msg.getChannel(),
                null,
                msg,
                null,
                turns,
                openMeetings,
                openTasks,
                primaryInsight);
    }

    @Transactional
    public List<ActionSuggestion> extractFromDirectMessage(DirectMessage msg, ConversationInsight primaryInsight) {
        if (msg == null || msg.getConversation() == null || msg.getConversation().getWorkspace() == null) {
            return List.of();
        }
        Workspace workspace = msg.getConversation().getWorkspace();
        List<DirectMessage> window = new ArrayList<>(
                directMessageRepository.findPageByConversationId(msg.getConversation().getId(), PageRequest.of(0, CONTEXT_WINDOW_SIZE))
                        .getContent());
        Collections.reverse(window);
        if (window.stream().noneMatch(m -> Objects.equals(m.getId(), msg.getId()))) {
            window.add(msg);
        }

        List<ContextTurn> turns = window.stream()
                .map(m -> new ContextTurn(m.getId(), m.getSender(), m.getContent(), m.getCreatedAt()))
                .toList();

        List<ActionSuggestion> openMeetings = actionSuggestionRepository.findOpenByDirectConversationIdAndActionType(
                msg.getConversation().getId(), ActionSuggestion.ActionType.MEETING);
        List<ActionSuggestion> openTasks = actionSuggestionRepository.findOpenByDirectConversationIdAndActionType(
                msg.getConversation().getId(), ActionSuggestion.ActionType.TASK);

        return processTurns(
                workspace,
                ActionSuggestion.SourceType.DIRECT_MESSAGE,
                null,
                msg.getConversation(),
                null,
                msg,
                turns,
                openMeetings,
                openTasks,
                primaryInsight);
    }

    private List<ActionSuggestion> processTurns(
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            List<ContextTurn> turns,
            List<ActionSuggestion> openMeetings,
            List<ActionSuggestion> openTasks,
            ConversationInsight primaryInsight) {

        ContextTurn latest = turns.get(turns.size() - 1);
        if (latest.content() == null || latest.content().isBlank()) {
            return List.of();
        }

        List<User> members = workspaceMembershipRepository.findByWorkspaceIdWithUser(workspace.getId())
                .stream()
                .map(WorkspaceMembership::getUser)
                .toList();

        // Try Groq contextual extraction when configured; otherwise use deterministic contextual engine.
        if (groqApiKey != null && !groqApiKey.isBlank()) {
            List<ActionSuggestion> groqResult = tryGroqContextualExtraction(
                    workspace, sourceType, channel, dmConversation, primaryChannelMsg, primaryDmMsg,
                    turns, openMeetings, openTasks, members, primaryInsight);
            if (groqResult != null) {
                return groqResult;
            }
        }

        return extractDeterministically(
                workspace, sourceType, channel, dmConversation, primaryChannelMsg, primaryDmMsg,
                turns, openMeetings, openTasks, members, primaryInsight);
    }

    // =========================================================================
    // Deterministic contextual engine
    // =========================================================================

    private List<ActionSuggestion> extractDeterministically(
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            List<ContextTurn> turns,
            List<ActionSuggestion> openMeetings,
            List<ActionSuggestion> openTasks,
            List<User> members,
            ConversationInsight primaryInsight) {

        ContextTurn latest = turns.get(turns.size() - 1);
        String text = latest.content().trim();
        LocalDate anchorDate = anchorDate(latest.createdAt());

        // 1. Check for multi-turn confirmation / clarification on an open MEETING suggestion first,
        //    but NEVER let an explicit task assignment hijack an unrelated open meeting.
        boolean explicitTask = isExplicitTaskStatement(text);
        if (!openMeetings.isEmpty() && (!explicitTask || PAT_MEETING_RESCHEDULE.matcher(text).find())) {
            ActionSuggestion latestOpenMeeting = openMeetings.get(0);
            ActionSuggestion updatedMeeting = tryApplyTurnToOpenMeeting(latestOpenMeeting, latest, text, anchorDate, members);
            if (updatedMeeting != null) {
                return List.of(updatedMeeting);
            }
        }

        // 2. Check for multi-turn confirmation / deadline refinement on an open TASK suggestion
        if (!openTasks.isEmpty() && !PAT_MEETING_PROPOSAL.matcher(text).find()) {
            ActionSuggestion updatedTask = tryApplyTurnToOpenTask(openTasks, latest, text, anchorDate, members);
            if (updatedTask != null) {
                return List.of(updatedTask);
            }
        }

        // 3. Guard against casual chatter, hypotheticals, historical completion, or pure questions
        if (isNonActionable(text)) {
            return List.of();
        }

        // 4. Handle multi-sentence messages that establish BOTH a task and a meeting independently
        List<ActionSuggestion> results = new ArrayList<>();
        String[] clauses = text.split("(?<=[.!?])\\s+");
        if (clauses.length > 1 && PAT_MEETING_PROPOSAL.matcher(text).find()) {
            for (String clause : clauses) {
                String trimmedClause = clause.trim();
                if (trimmedClause.isEmpty() || isNonActionable(trimmedClause)) continue;
                if (PAT_MEETING_PROPOSAL.matcher(trimmedClause).find()) {
                    ActionSuggestion m = createMeetingSuggestion(
                            workspace, sourceType, channel, dmConversation,
                            primaryChannelMsg, primaryDmMsg, latest, trimmedClause, anchorDate, members, openMeetings, primaryInsight);
                    if (m != null) results.add(m);
                } else {
                    ActionSuggestion t = tryCreateTaskSuggestion(
                            workspace, sourceType, channel, dmConversation,
                            primaryChannelMsg, primaryDmMsg, latest, trimmedClause, anchorDate, members, openTasks, primaryInsight);
                    if (t != null) results.add(t);
                }
            }
            if (!results.isEmpty()) {
                return results;
            }
        }

        // 5. Fresh MEETING proposal
        if (PAT_MEETING_PROPOSAL.matcher(text).find()) {
            ActionSuggestion meetingSuggestion = createMeetingSuggestion(
                    workspace, sourceType, channel, dmConversation,
                    primaryChannelMsg, primaryDmMsg, latest, text, anchorDate, members, openMeetings, primaryInsight);
            return meetingSuggestion != null ? List.of(meetingSuggestion) : List.of();
        }

        // 6. Fresh TASK commitment
        ActionSuggestion taskSuggestion = tryCreateTaskSuggestion(
                workspace, sourceType, channel, dmConversation,
                primaryChannelMsg, primaryDmMsg, latest, text, anchorDate, members, openTasks, primaryInsight);
        return taskSuggestion != null ? List.of(taskSuggestion) : List.of();
    }

    private ActionSuggestion tryApplyTurnToOpenMeeting(
            ActionSuggestion openMeeting,
            ContextTurn latest,
            String text,
            LocalDate anchorDate,
            List<User> members) {

        if (PAT_MEETING_PROPOSAL.matcher(text).find()) {
            return null;
        }

        LocalDate date = ruleAnalyzer.parseDate(text, anchorDate, true);
        LocalTime startTime = ruleAnalyzer.parseLocalTime(text);
        LocalTime[] range = parseTimeRange(text);
        if (range != null) {
            startTime = range[0];
        }
        boolean isAvailability = PAT_AVAILABILITY_CONFIRM.matcher(text).find();

        // Only update open meeting if turn provides date/time OR explicit availability confirmation
        if (date == null && startTime == null && !isAvailability) {
            return null;
        }

        boolean changed = false;
        LocalDate currentDate = openMeeting.getProposedStartTime() != null ? openMeeting.getProposedStartTime().toLocalDate() : null;
        LocalTime currentTime = openMeeting.getProposedStartTime() != null ? openMeeting.getProposedStartTime().toLocalTime() : null;

        LocalDate resolvedDate = date != null ? date : currentDate;
        LocalTime resolvedTime = startTime != null ? startTime : currentTime;

        // If user sent only a date without time (or vice-versa) while the other is still missing, remember partial progress in reasoning/description
        List<String> missing = new ArrayList<>();
        if (openMeeting.getTitle() == null || openMeeting.getTitle().isBlank() || "Team meeting".equalsIgnoreCase(openMeeting.getTitle())) {
            if (isGenericMeetingTitle(openMeeting.getTitle())) {
                missing.add("title");
            }
        }
        if (resolvedDate == null) missing.add("date");
        if (resolvedTime == null) missing.add("time");

        if (resolvedDate != null && resolvedTime != null) {
            LocalDateTime startDt = LocalDateTime.of(resolvedDate, resolvedTime);
            if (!Objects.equals(openMeeting.getProposedStartTime(), startDt)) {
                openMeeting.setProposedStartTime(startDt);
                changed = true;
            }
            if (range != null && range[1] != null) {
                openMeeting.setProposedEndTime(LocalDateTime.of(resolvedDate, range[1]));
            }
        } else if (resolvedDate != null) {
            // Preserve partial date in dueDate temporarily until time arrives so no detail is lost
            if (!Objects.equals(openMeeting.getDueDate(), resolvedDate)) {
                openMeeting.setDueDate(resolvedDate);
                changed = true;
            }
        } else if (openMeeting.getDueDate() != null && resolvedTime != null) {
            LocalDateTime startDt = LocalDateTime.of(openMeeting.getDueDate(), resolvedTime);
            openMeeting.setProposedStartTime(startDt);
            openMeeting.setDueDate(null);
            missing.remove("date");
            changed = true;
        }

        if (date != null && resolvedTime == null && openMeeting.getDueDate() == null) {
            openMeeting.setDueDate(date);
            changed = true;
        }

        // Add sender and any mentioned workspace members to participantIds
        LinkedHashSet<Long> participantIds = new LinkedHashSet<>(mapper.parseLongList(openMeeting.getParticipantIdsJson()));
        if (latest.sender() != null && participantIds.add(latest.sender().getId())) {
            changed = true;
        }
        for (Long mentionedId : resolveMentionedMemberIds(text, members)) {
            if (participantIds.add(mentionedId)) {
                changed = true;
            }
        }
        openMeeting.setParticipantIdsJson(mapper.writeLongList(new ArrayList<>(participantIds)));

        // Recompute missing status cleanly considering temporary dueDate fallback
        missing.clear();
        if (isGenericMeetingTitle(openMeeting.getTitle())) missing.add("title");
        if (openMeeting.getProposedStartTime() == null) {
            if (openMeeting.getDueDate() == null) missing.add("date");
            if (resolvedTime == null) missing.add("time");
        }
        openMeeting.setMissingFieldsJson(mapper.writeStringList(missing));
        if (missing.isEmpty()) {
            openMeeting.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
            openMeeting.setClarificationPrompt(null);
            openMeeting.setConfidenceScore(BigDecimal.valueOf(0.92).setScale(3, RoundingMode.HALF_UP));
            openMeeting.setConfidenceLabel(ActionSuggestion.ConfidenceLabel.HIGH);
        } else {
            openMeeting.setLifecycleStatus(ActionSuggestion.LifecycleStatus.NEEDS_DETAILS);
            openMeeting.setClarificationPrompt(buildClarificationPrompt(openMeeting.getTitle(), missing));
        }

        appendTurnMetadata(openMeeting, latest);
        if (isAvailability && openMeeting.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.PENDING) {
            openMeeting.setConfidenceScore(BigDecimal.valueOf(0.95).setScale(3, RoundingMode.HALF_UP));
            openMeeting.setConfidenceLabel(ActionSuggestion.ConfidenceLabel.HIGH);
        }

        if (!changed && !isAvailability) {
            return null;
        }

        ActionSuggestion saved = actionSuggestionRepository.save(openMeeting);
        mapper.broadcastSuggestionEvent(saved, "UPSERT");
        return saved;
    }

    private ActionSuggestion tryApplyTurnToOpenTask(
            List<ActionSuggestion> openTasks,
            ContextTurn latest,
            String text,
            LocalDate anchorDate,
            List<User> members) {

        boolean confirmsTask = PAT_TASK_CONFIRM.matcher(text).find();
        if (!confirmsTask) {
            return null;
        }

        User sender = latest.sender();
        ActionSuggestion target = null;
        for (ActionSuggestion candidate : openTasks) {
            boolean matchesAssignee = candidate.getSuggestedAssignee() != null && sender != null
                    && Objects.equals(candidate.getSuggestedAssignee().getId(), sender.getId());
            boolean unassignedOpen = candidate.getSuggestedAssignee() == null;
            if (matchesAssignee || unassignedOpen) {
                target = candidate;
                break;
            }
        }
        if (target == null) {
            target = openTasks.get(0);
        }

        if (target.getSuggestedAssignee() == null && sender != null) {
            target.setSuggestedAssignee(sender);
            target.setSuggestedAssigneeName(displayNameOf(sender));
        }

        LocalDate updatedDue = ruleAnalyzer.parseDate(text, anchorDate, true);
        if (updatedDue != null) {
            target.setDueDate(updatedDue);
        }
        String updatedTime = ruleAnalyzer.parseTime(text);
        if (updatedTime != null) {
            target.setDueTime(updatedTime);
        }

        target.setConfidenceScore(BigDecimal.valueOf(0.93).setScale(3, RoundingMode.HALF_UP));
        target.setConfidenceLabel(ActionSuggestion.ConfidenceLabel.HIGH);
        target.setReasoning("Task commitment confirmed in follow-up reply by " + displayNameOf(sender));
        appendTurnMetadata(target, latest);

        ActionSuggestion saved = actionSuggestionRepository.save(target);
        mapper.broadcastSuggestionEvent(saved, "UPSERT");
        return saved;
    }

    private ActionSuggestion createMeetingSuggestion(
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            ContextTurn latest,
            String text,
            LocalDate anchorDate,
            List<User> members,
            List<ActionSuggestion> openMeetings,
            ConversationInsight primaryInsight) {

        String title = extractMeetingTitle(text);
        LocalDate date = ruleAnalyzer.parseDate(text, anchorDate, true);
        LocalTime startTime = ruleAnalyzer.parseLocalTime(text);
        LocalTime endTime = null;
        LocalTime[] range = parseTimeRange(text);
        if (range != null) {
            startTime = range[0];
            endTime = range[1];
        }

        // Prevent duplicate open suggestion only when both share an identical specific (non-generic) title
        String normTitle = normalizeTitle(title);
        if (!isGenericMeetingTitle(title)) {
            for (ActionSuggestion existing : openMeetings) {
                if (normalizeTitle(existing.getTitle()).equals(normTitle)) {
                    return tryApplyTurnToOpenMeeting(existing, latest, text, anchorDate, members);
                }
            }
        }

        List<String> missing = new ArrayList<>();
        if (isGenericMeetingTitle(title)) {
            missing.add("title");
        }
        if (date == null) {
            missing.add("date");
        }
        if (startTime == null) {
            missing.add("time");
        }

        LinkedHashSet<Long> participantIds = new LinkedHashSet<>();
        if (latest.sender() != null) {
            participantIds.add(latest.sender().getId());
        }
        participantIds.addAll(resolveMentionedMemberIds(text, members));

        String fp = fingerprint(workspace.getId(), scopeKey(sourceType, channel, dmConversation),
                "MEETING", latest.id(), normTitle);
        if (actionSuggestionRepository.existsByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp)) {
            return actionSuggestionRepository.findByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp).orElse(null);
        }

        ActionSuggestion s = new ActionSuggestion();
        s.setWorkspace(workspace);
        s.setSourceType(sourceType);
        s.setChannel(channel);
        s.setDirectConversation(dmConversation);
        s.setPrimaryChannelMessage(primaryChannelMsg);
        s.setPrimaryDmMessage(primaryDmMsg);
        s.setSourceAuthor(latest.sender());
        s.setSourceMessageIdsJson(mapper.writeLongList(List.of(latest.id())));
        s.setSourceExcerpt(formatTurnExcerpt(latest));
        s.setActionType(ActionSuggestion.ActionType.MEETING);
        s.setTitle(title);
        s.setDescription(text);
        s.setPriority("MEDIUM");
        s.setTimezone(DEFAULT_ZONE.getId());
        s.setParticipantIdsJson(mapper.writeLongList(new ArrayList<>(participantIds)));
        s.setSourceInsight(primaryInsight);
        s.setDedupFingerprint(fp);

        if (date != null && startTime != null) {
            s.setProposedStartTime(LocalDateTime.of(date, startTime));
            if (endTime != null && endTime.isAfter(startTime)) {
                s.setProposedEndTime(LocalDateTime.of(date, endTime));
            }
        } else if (date != null) {
            s.setDueDate(date);
        }

        if (missing.isEmpty()) {
            s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
            s.setMissingFieldsJson("[]");
            s.setConfidenceScore(BigDecimal.valueOf(0.88).setScale(3, RoundingMode.HALF_UP));
            s.setConfidenceLabel(ActionSuggestion.ConfidenceLabel.HIGH);
            s.setReasoning("Meeting proposal detected with explicit date and time.");
        } else {
            s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.NEEDS_DETAILS);
            s.setMissingFieldsJson(mapper.writeStringList(missing));
            s.setClarificationPrompt(buildClarificationPrompt(title, missing));
            s.setConfidenceScore(BigDecimal.valueOf(0.68).setScale(3, RoundingMode.HALF_UP));
            s.setConfidenceLabel(ActionSuggestion.ConfidenceLabel.MEDIUM);
            s.setReasoning("Meeting proposal detected; awaiting missing scheduling details.");
        }

        return saveAndBroadcast(s);
    }

    private ActionSuggestion tryCreateTaskSuggestion(
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            ContextTurn latest,
            String text,
            LocalDate anchorDate,
            List<User> members,
            List<ActionSuggestion> openTasks,
            ConversationInsight primaryInsight) {

        User assignee = null;
        String assigneeName = null;
        String rawAction = null;
        double confidence = 0.0;
        String reason = null;

        Matcher directMatcher = PAT_DIRECT_TASK_ASSIGN.matcher(text);
        Matcher explicitTaskPhrase = PAT_EXPLICIT_TASK_PHRASE.matcher(text);
        Matcher namedObligation = PAT_NAMED_OBLIGATION.matcher(text);
        Matcher selfMatcher = PAT_SELF_COMMITMENT.matcher(text);
        Matcher unassignedMatcher = PAT_UNASSIGNED_TASK.matcher(text);

        if (explicitTaskPhrase.find()) {
            String candidateName = explicitTaskPhrase.group(1);
            String body = explicitTaskPhrase.group(2);
            if (!PAT_ACTION_VERB.matcher(body).find()) {
                return null;
            }
            assignee = resolveWorkspaceMemberByName(candidateName, members);
            assigneeName = assignee != null ? displayNameOf(assignee) : null;
            rawAction = body;
            confidence = assignee != null ? 0.91 : 0.78;
            reason = "Explicit task assignment addressed in conversation.";
        } else if (directMatcher.find()) {
            String candidateName = directMatcher.group(1);
            String body = directMatcher.group(2);
            if (!PAT_ACTION_VERB.matcher(body).find()) {
                return null;
            }
            assignee = resolveWorkspaceMemberByName(candidateName, members);
            assigneeName = assignee != null ? displayNameOf(assignee) : null;
            rawAction = body;
            confidence = assignee != null ? 0.89 : 0.78;
            reason = "Direct task request addressed in conversation.";
        } else if (unassignedMatcher.find()) {
            String body = unassignedMatcher.group(1);
            if (!PAT_ACTION_VERB.matcher(body).find()) {
                return null;
            }
            assignee = null;
            assigneeName = null;
            rawAction = body;
            confidence = 0.76;
            reason = "Unassigned team action item detected.";
        } else if (selfMatcher.find()) {
            String body = selfMatcher.group(1);
            if (!PAT_ACTION_VERB.matcher(body).find()) {
                return null;
            }
            assignee = latest.sender();
            assigneeName = displayNameOf(assignee);
            rawAction = body;
            confidence = 0.84;
            reason = "Personal task commitment stated by sender.";
        } else if (namedObligation.find() && !isTeamPronoun(namedObligation.group(1))) {
            String candidateName = namedObligation.group(1);
            String body = namedObligation.group(2);
            if (PAT_ACTION_VERB.matcher(body).find()) {
                assignee = resolveWorkspaceMemberByName(candidateName, members);
                assigneeName = assignee != null ? displayNameOf(assignee) : null;
                rawAction = body;
                confidence = assignee != null ? 0.84 : 0.74;
                reason = "Task responsibility identified for member.";
            }
        }

        if (rawAction == null || rawAction.isBlank()) {
            return null;
        }

        String cleanTitle = cleanTaskTitle(rawAction);
        if (cleanTitle.isBlank() || cleanTitle.length() < 4) {
            return null;
        }

        // Prevent duplicate open task suggestion with same normalized title in same conversation
        String normTitle = normalizeTitle(cleanTitle);
        for (ActionSuggestion existing : openTasks) {
            if (normalizeTitle(existing.getTitle()).equals(normTitle)) {
                return existing;
            }
        }

        LocalDate dueDate = ruleAnalyzer.parseDate(text, anchorDate, true);
        String dueTime = ruleAnalyzer.parseTime(text);
        String priority = detectPriority(text);

        String fp = fingerprint(workspace.getId(), scopeKey(sourceType, channel, dmConversation),
                "TASK", latest.id(), normTitle);
        if (actionSuggestionRepository.existsByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp)) {
            return actionSuggestionRepository.findByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp).orElse(null);
        }

        ActionSuggestion s = new ActionSuggestion();
        s.setWorkspace(workspace);
        s.setSourceType(sourceType);
        s.setChannel(channel);
        s.setDirectConversation(dmConversation);
        s.setPrimaryChannelMessage(primaryChannelMsg);
        s.setPrimaryDmMessage(primaryDmMsg);
        s.setSourceAuthor(latest.sender());
        s.setSourceMessageIdsJson(mapper.writeLongList(List.of(latest.id())));
        s.setSourceExcerpt(formatTurnExcerpt(latest));
        s.setActionType(ActionSuggestion.ActionType.TASK);
        s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
        s.setTitle(truncate(cleanTitle, 490));
        s.setDescription(text);
        s.setPriority(priority);
        s.setSuggestedAssignee(assignee);
        s.setSuggestedAssigneeName(assigneeName);
        s.setDueDate(dueDate);
        s.setDueTime(dueTime);
        s.setTimezone(DEFAULT_ZONE.getId());
        s.setMissingFieldsJson("[]");
        s.setConfidenceScore(BigDecimal.valueOf(confidence).setScale(3, RoundingMode.HALF_UP));
        s.setConfidenceLabel(confidence >= 0.80 ? ActionSuggestion.ConfidenceLabel.HIGH : ActionSuggestion.ConfidenceLabel.MEDIUM);
        s.setReasoning(reason);
        s.setSourceInsight(primaryInsight);
        s.setDedupFingerprint(fp);

        return saveAndBroadcast(s);
    }

    // =========================================================================
    // Optional Groq LLM contextual extraction with strict validation
    // =========================================================================

    private List<ActionSuggestion> tryGroqContextualExtraction(
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            List<ContextTurn> turns,
            List<ActionSuggestion> openMeetings,
            List<ActionSuggestion> openTasks,
            List<User> members,
            ConversationInsight primaryInsight) {
        try {
            ContextTurn latest = turns.get(turns.size() - 1);
            if (isNonActionable(latest.content())) {
                return List.of();
            }

            LocalDate anchorDate = anchorDate(latest.createdAt());
            StringBuilder contextBuilder = new StringBuilder();
            for (ContextTurn t : turns) {
                contextBuilder.append("[msgId=").append(t.id())
                        .append("][time=").append(t.createdAt() != null ? t.createdAt().atZone(DEFAULT_ZONE).toLocalDateTime() : "")
                        .append("] ").append(displayNameOf(t.sender()))
                        .append(": ").append(t.content()).append("\n");
            }

            StringBuilder memberNames = new StringBuilder();
            for (User u : members) {
                if (!memberNames.isEmpty()) memberNames.append(", ");
                memberNames.append(displayNameOf(u)).append(" (id=").append(u.getId()).append(")");
            }

            String systemPrompt = """
                You are Talksy's Smart Action Extraction engine.
                Analyze the latest conversation turn in context of recent messages and open suggestions.
                Return ONLY valid JSON:
                {
                  "actions": [
                    {
                      "actionType": "TASK" | "MEETING",
                      "updatesOpenSuggestionId": number | null,
                      "title": "concise action title",
                      "description": "optional details",
                      "priority": "LOW" | "MEDIUM" | "HIGH" | "URGENT",
                      "assigneeName": "member name or null",
                      "dueDate": "YYYY-MM-DD or null",
                      "dueTime": "HH:mm or null",
                      "proposedStartDate": "YYYY-MM-DD or null",
                      "proposedStartTime": "HH:mm or null",
                      "proposedEndTime": "HH:mm or null",
                      "participantNames": ["member names"],
                      "needsDetails": boolean,
                      "missingFields": ["date","time","title"],
                      "clarificationPrompt": "short prompt if needsDetails else null",
                      "confidenceScore": 0.0 to 1.0,
                      "reasoning": "short explanation",
                      "sourceMessageIds": [message IDs]
                    }
                  ]
                }
                Strict Rules:
                - NEVER invent dates, times, durations, titles, or member names not grounded in the messages.
                - NEVER merge a task assignment into an open MEETING suggestion, or a meeting into an open TASK suggestion.
                - If a single message establishes BOTH a task commitment AND a separate meeting/review proposal, return TWO separate objects in the actions array (one TASK and one MEETING).
                - Only set updatesOpenSuggestionId when the latest message clearly refers to that exact open suggestion (same actionType and topic).
                - If latest turn confirms or refines an open suggestion, set updatesOpenSuggestionId to that ID.
                - Ignore casual greetings, jokes, hypothetical "what if/maybe someday" wishes, pure questions without commitment, and already-completed historical updates.
                - For unassigned tasks ("Someone should..."), assigneeName MUST be null.
                - If a meeting proposal misses date, time, or topic, set needsDetails=true and list missingFields.
                - Resolve relative dates relative to anchor date """ + anchorDate + " (timezone " + DEFAULT_ZONE.getId() + ").\n"
                    + "Workspace members: " + memberNames;

            StringBuilder userPrompt = new StringBuilder();
            userPrompt.append("Conversation history:\n").append(contextBuilder).append("\n");
            if (!openMeetings.isEmpty() || !openTasks.isEmpty()) {
                userPrompt.append("Open unapproved suggestions:\n");
                for (ActionSuggestion om : openMeetings) {
                    userPrompt.append("- id=").append(om.getId()).append(" MEETING title=\"").append(om.getTitle())
                            .append("\" status=").append(om.getLifecycleStatus())
                            .append(" start=").append(om.getProposedStartTime()).append("\n");
                }
                for (ActionSuggestion ot : openTasks) {
                    userPrompt.append("- id=").append(ot.getId()).append(" TASK title=\"").append(ot.getTitle())
                            .append("\" assignee=").append(ot.getSuggestedAssigneeName())
                            .append(" due=").append(ot.getDueDate()).append("\n");
                }
            }
            userPrompt.append("\nEvaluate ONLY the latest message id=").append(latest.id()).append(".");

            Map<String, Object> reqBody = new LinkedHashMap<>();
            reqBody.put("model", groqModel);
            reqBody.put("temperature", 0.1);
            reqBody.put("response_format", Map.of("type", "json_object"));
            reqBody.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt.toString())
            ));

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(groqApiKey);

            ResponseEntity<String> resp = restTemplate.exchange(
                    GROQ_API_URL, HttpMethod.POST, new HttpEntity<>(reqBody, headers), String.class);
            if (!resp.getStatusCode().is2xxSuccessful() || resp.getBody() == null) {
                return null;
            }

            JsonNode root = objectMapper.readTree(resp.getBody());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) return null;

            JsonNode parsed = objectMapper.readTree(content);
            JsonNode actionsNode = parsed.path("actions");
            if (!actionsNode.isArray()) return null;

            if (actionsNode.isEmpty()) {
                ContextTurn latestTurn = turns.get(turns.size() - 1);
                if (!openMeetings.isEmpty() && PAT_AVAILABILITY_CONFIRM.matcher(latestTurn.content()).find()) {
                    ActionSuggestion updated = tryApplyTurnToOpenMeeting(
                            openMeetings.get(0), latestTurn, latestTurn.content().trim(), anchorDate, members);
                    if (updated != null) {
                        return List.of(updated);
                    }
                }
                return List.of();
            }

            List<ActionSuggestion> created = new ArrayList<>();
            for (JsonNode a : actionsNode) {
                ActionSuggestion converted = persistGroqActionNode(
                        a, workspace, sourceType, channel, dmConversation,
                        primaryChannelMsg, primaryDmMsg, latest, turns,
                        openMeetings, openTasks, members, primaryInsight);
                if (converted != null) {
                    created.add(converted);
                }
            }
            // Safeguard: if a multi-clause message clearly contains both a meeting proposal and a task
            // and the LLM only emitted one of them, deterministically extract the missing counterpart.
            boolean hasMeeting = created.stream().anyMatch(s -> s.getActionType() == ActionSuggestion.ActionType.MEETING);
            boolean hasTask = created.stream().anyMatch(s -> s.getActionType() == ActionSuggestion.ActionType.TASK);
            String latestText = latest.content().trim();
            if (!hasMeeting && PAT_MEETING_PROPOSAL.matcher(latestText).find()) {
                for (String clause : latestText.split("(?<=[.!?])\\s+")) {
                    if (PAT_MEETING_PROPOSAL.matcher(clause).find()) {
                        ActionSuggestion m = createMeetingSuggestion(
                                workspace, sourceType, channel, dmConversation,
                                primaryChannelMsg, primaryDmMsg, latest, clause.trim(),
                                anchorDate, members, openMeetings, primaryInsight);
                        if (m != null) created.add(m);
                    }
                }
            }
            if (!hasTask && isExplicitTaskStatement(latestText)) {
                for (String clause : latestText.split("(?<=[.!?])\\s+")) {
                    if (isExplicitTaskStatement(clause) && !PAT_MEETING_PROPOSAL.matcher(clause).find()) {
                        ActionSuggestion t = tryCreateTaskSuggestion(
                                workspace, sourceType, channel, dmConversation,
                                primaryChannelMsg, primaryDmMsg, latest, clause.trim(),
                                anchorDate, members, openTasks, primaryInsight);
                        if (t != null) created.add(t);
                    }
                }
            }
            log.debug("Groq returned {} actions for msg {}: {}", created.size(), latest.id(),
                    created.stream().map(s -> s.getId() + ":" + s.getActionType()).toList());
            return created;
        } catch (Exception ex) {
            log.warn("Groq contextual extraction unavailable, falling back to deterministic analyzer: {}", ex.getMessage());
            return null;
        }
    }

    private ActionSuggestion persistGroqActionNode(
            JsonNode a,
            Workspace workspace,
            ActionSuggestion.SourceType sourceType,
            Channel channel,
            DirectConversation dmConversation,
            ChannelMessage primaryChannelMsg,
            DirectMessage primaryDmMsg,
            ContextTurn latest,
            List<ContextTurn> turns,
            List<ActionSuggestion> openMeetings,
            List<ActionSuggestion> openTasks,
            List<User> members,
            ConversationInsight primaryInsight) {

        String typeStr = a.path("actionType").asText("").toUpperCase(Locale.ROOT);
        if (!"TASK".equals(typeStr) && !"MEETING".equals(typeStr)) {
            return null;
        }
        ActionSuggestion.ActionType actionType = ActionSuggestion.ActionType.valueOf(typeStr);

        Long openId = a.hasNonNull("updatesOpenSuggestionId") ? a.path("updatesOpenSuggestionId").asLong() : null;
        ActionSuggestion target = null;
        if (openId != null) {
            if (actionType == ActionSuggestion.ActionType.MEETING) {
                for (ActionSuggestion om : openMeetings) {
                    if (om.getId().equals(openId)) { target = om; break; }
                }
                // Do not merge a fresh meeting proposal into an already-PENDING meeting
                if (target != null
                        && target.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.PENDING
                        && target.getProposedStartTime() != null
                        && PAT_MEETING_PROPOSAL.matcher(latest.content()).find()) {
                    target = null;
                }
            } else if (actionType == ActionSuggestion.ActionType.TASK) {
                for (ActionSuggestion ot : openTasks) {
                    if (ot.getId().equals(openId)) { target = ot; break; }
                }
            }
        }
        // Guard: if the latest message is an explicit task assignment, never let Groq classify it as a MEETING update
        if (actionType == ActionSuggestion.ActionType.MEETING
                && isExplicitTaskStatement(latest.content())
                && !PAT_MEETING_PROPOSAL.matcher(latest.content()).find()
                && !PAT_MEETING_RESCHEDULE.matcher(latest.content()).find()) {
            return tryCreateTaskSuggestion(
                    workspace, sourceType, channel, dmConversation,
                    primaryChannelMsg, primaryDmMsg, latest, latest.content().trim(),
                    anchorDate(latest.createdAt()), members, openTasks, primaryInsight);
        }

        String title = a.path("title").asText("").trim();
        if (title.isBlank() && target == null) {
            if (actionType == ActionSuggestion.ActionType.MEETING) {
                title = extractMeetingTitle(latest.content());
            } else {
                return null;
            }
        }

        if (target != null) {
            if (!title.isBlank() && isGenericMeetingTitle(target.getTitle())) {
                target.setTitle(truncate(title, 490));
            }
            if (actionType == ActionSuggestion.ActionType.TASK) {
                String assigneeName = a.path("assigneeName").asText(null);
                if (assigneeName != null && !assigneeName.isBlank()) {
                    User resolved = resolveWorkspaceMemberByName(assigneeName, members);
                    if (resolved != null) {
                        target.setSuggestedAssignee(resolved);
                        target.setSuggestedAssigneeName(displayNameOf(resolved));
                    }
                }
                LocalDate dd = validateAndResolveDate(safeParseDate(a.path("dueDate").asText(null)), latest.content(), anchorDate(latest.createdAt()));
                if (dd != null) target.setDueDate(dd);
                String dt = a.path("dueTime").asText(null);
                if (dt != null && !dt.isBlank()) target.setDueTime(dt);
            } else {
                LocalDate sd = validateAndResolveDate(safeParseDate(a.path("proposedStartDate").asText(null)), latest.content(), anchorDate(latest.createdAt()));
                if (sd == null && target.getProposedStartTime() != null) {
                    sd = target.getProposedStartTime().toLocalDate();
                } else if (sd == null && target.getDueDate() != null) {
                    sd = target.getDueDate();
                }
                LocalTime st = safeParseTime(a.path("proposedStartTime").asText(null));
                if (st == null) st = ruleAnalyzer.parseLocalTime(latest.content());
                LocalTime et = safeParseTime(a.path("proposedEndTime").asText(null));
                if (sd != null && st != null) {
                    target.setProposedStartTime(LocalDateTime.of(sd, st));
                    if (et != null && et.isAfter(st)) {
                        target.setProposedEndTime(LocalDateTime.of(sd, et));
                    }
                    target.setMissingFieldsJson("[]");
                    target.setClarificationPrompt(null);
                    target.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
                }
                LinkedHashSet<Long> pids = new LinkedHashSet<>(mapper.parseLongList(target.getParticipantIdsJson()));
                if (latest.sender() != null) pids.add(latest.sender().getId());
                if (a.path("participantNames").isArray()) {
                    for (JsonNode pn : a.path("participantNames")) {
                        User resolved = resolveWorkspaceMemberByName(pn.asText(""), members);
                        if (resolved != null) pids.add(resolved.getId());
                    }
                }
                target.setParticipantIdsJson(mapper.writeLongList(new ArrayList<>(pids)));
            }
            double conf = clampConfidence(a.path("confidenceScore").asDouble(0.85));
            target.setConfidenceScore(BigDecimal.valueOf(conf).setScale(3, RoundingMode.HALF_UP));
            target.setConfidenceLabel(conf >= 0.80 ? ActionSuggestion.ConfidenceLabel.HIGH : ActionSuggestion.ConfidenceLabel.MEDIUM);
            appendTurnMetadata(target, latest);
            ActionSuggestion saved = actionSuggestionRepository.save(target);
            mapper.broadcastSuggestionEvent(saved, "UPSERT");
            return saved;
        }

        // Fresh suggestion
        String normTitle = normalizeTitle(title);
        String fp = fingerprint(workspace.getId(), scopeKey(sourceType, channel, dmConversation),
                actionType.name(), latest.id(), normTitle);
        if (actionSuggestionRepository.existsByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp)) {
            return actionSuggestionRepository.findByWorkspaceIdAndDedupFingerprint(workspace.getId(), fp).orElse(null);
        }

        ActionSuggestion s = new ActionSuggestion();
        s.setWorkspace(workspace);
        s.setSourceType(sourceType);
        s.setChannel(channel);
        s.setDirectConversation(dmConversation);
        s.setPrimaryChannelMessage(primaryChannelMsg);
        s.setPrimaryDmMessage(primaryDmMsg);
        s.setSourceAuthor(latest.sender());
        s.setSourceMessageIdsJson(mapper.writeLongList(extractValidMsgIds(a.path("sourceMessageIds"), turns, latest.id())));
        s.setSourceExcerpt(formatTurnExcerpt(latest));
        s.setActionType(actionType);
        s.setTitle(truncate(title, 490));
        s.setDescription(a.path("description").asText(latest.content()));
        s.setPriority(normalizePriority(a.path("priority").asText("MEDIUM")));
        s.setTimezone(DEFAULT_ZONE.getId());
        s.setSourceInsight(primaryInsight);
        s.setDedupFingerprint(fp);
        s.setReasoning(truncate(a.path("reasoning").asText("Detected from conversation context."), 490));

        double conf = clampConfidence(a.path("confidenceScore").asDouble(0.80));
        s.setConfidenceScore(BigDecimal.valueOf(conf).setScale(3, RoundingMode.HALF_UP));
        s.setConfidenceLabel(conf >= 0.80 ? ActionSuggestion.ConfidenceLabel.HIGH : ActionSuggestion.ConfidenceLabel.MEDIUM);

        if (actionType == ActionSuggestion.ActionType.TASK) {
            String assigneeName = a.path("assigneeName").asText(null);
            User resolved = resolveWorkspaceMemberByName(assigneeName, members);
            s.setSuggestedAssignee(resolved);
            s.setSuggestedAssigneeName(resolved != null ? displayNameOf(resolved) : null);
            s.setDueDate(validateAndResolveDate(safeParseDate(a.path("dueDate").asText(null)), latest.content(), anchorDate(latest.createdAt())));
            String dt = a.path("dueTime").asText(null);
            s.setDueTime((dt != null && !dt.isBlank()) ? dt : ruleAnalyzer.parseTime(latest.content()));
            s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
            s.setMissingFieldsJson("[]");
        } else {
            LocalDate sd = validateAndResolveDate(safeParseDate(a.path("proposedStartDate").asText(null)), latest.content(), anchorDate(latest.createdAt()));
            LocalTime st = safeParseTime(a.path("proposedStartTime").asText(null));
            if (st == null) st = ruleAnalyzer.parseLocalTime(latest.content());
            LocalTime et = safeParseTime(a.path("proposedEndTime").asText(null));
            if (sd != null && st != null) {
                s.setProposedStartTime(LocalDateTime.of(sd, st));
                if (et != null && et.isAfter(st)) {
                    s.setProposedEndTime(LocalDateTime.of(sd, et));
                }
                s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
                s.setMissingFieldsJson("[]");
            } else {
                if (sd != null) s.setDueDate(sd);
                List<String> missing = new ArrayList<>();
                if (sd == null) missing.add("date");
                if (st == null) missing.add("time");
                s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.NEEDS_DETAILS);
                s.setMissingFieldsJson(mapper.writeStringList(missing));
                String prompt = a.path("clarificationPrompt").asText(null);
                s.setClarificationPrompt(prompt != null && !prompt.isBlank()
                        ? truncate(prompt, 490)
                        : buildClarificationPrompt(title, missing));
            }
            LinkedHashSet<Long> pids = new LinkedHashSet<>();
            if (latest.sender() != null) pids.add(latest.sender().getId());
            if (a.path("participantNames").isArray()) {
                for (JsonNode pn : a.path("participantNames")) {
                    User resolved = resolveWorkspaceMemberByName(pn.asText(""), members);
                    if (resolved != null) pids.add(resolved.getId());
                }
            }
            s.setParticipantIdsJson(mapper.writeLongList(new ArrayList<>(pids)));
        }

        return saveAndBroadcast(s);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private ActionSuggestion saveAndBroadcast(ActionSuggestion suggestion) {
        try {
            ActionSuggestion saved = persistenceHelper.saveActionSuggestion(suggestion);
            mapper.broadcastSuggestionEvent(saved, "UPSERT");
            return saved;
        } catch (DataIntegrityViolationException e) {
            log.debug("Duplicate action suggestion suppressed by DB constraint: {}", e.getMessage());
            return actionSuggestionRepository.findByWorkspaceIdAndDedupFingerprint(
                    suggestion.getWorkspace().getId(), suggestion.getDedupFingerprint()).orElse(null);
        }
    }

    private void appendTurnMetadata(ActionSuggestion s, ContextTurn latest) {
        LinkedHashSet<Long> msgIds = new LinkedHashSet<>(mapper.parseLongList(s.getSourceMessageIdsJson()));
        msgIds.add(latest.id());
        s.setSourceMessageIdsJson(mapper.writeLongList(new ArrayList<>(msgIds)));

        String addition = formatTurnExcerpt(latest);
        String existing = s.getSourceExcerpt();
        if (existing == null || existing.isBlank()) {
            s.setSourceExcerpt(addition);
        } else if (!existing.contains(addition)) {
            String combined = existing + "\n" + addition;
            s.setSourceExcerpt(truncate(combined, 1200));
        }
    }

    private String formatTurnExcerpt(ContextTurn turn) {
        return displayNameOf(turn.sender()) + ": " + turn.content().trim();
    }

    private boolean isExplicitTaskStatement(String text) {
        if (text == null || text.isBlank()) return false;
        String trimmed = text.trim();
        if (PAT_EXPLICIT_TASK_PHRASE.matcher(trimmed).find()
                || PAT_NAMED_OBLIGATION.matcher(trimmed).find()
                || PAT_SELF_COMMITMENT.matcher(trimmed).find()
                || PAT_UNASSIGNED_TASK.matcher(trimmed).find()) {
            return true;
        }
        Matcher direct = PAT_DIRECT_TASK_ASSIGN.matcher(trimmed);
        if (direct.find()) {
            String first = direct.group(1).toLowerCase(Locale.ROOT);
            String body = direct.group(2);
            if (Set.of("yes", "no", "sure", "ok", "okay", "thanks", "actually", "update", "note", "hey", "hi").contains(first)) {
                return false;
            }
            return PAT_ACTION_VERB.matcher(body).find();
        }
        return false;
    }

    private boolean isNonActionable(String text) {
        String trimmed = text.trim();
        if (PAT_CASUAL_GREETING.matcher(trimmed).matches()) return true;
        if (PAT_SMALL_TALK.matcher(trimmed).find()) return true;
        if (PAT_HISTORICAL_COMPLETED.matcher(trimmed).find()) return true;
        if (PAT_HYPOTHETICAL.matcher(trimmed).find()) return true;
        if (PAT_STATUS_QUESTION.matcher(trimmed).matches()) return true;
        return false;
    }

    private boolean isTeamPronoun(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return Set.of("someone", "somebody", "we", "team", "everyone", "everybody", "anyone", "nobody", "i", "you", "they").contains(lower);
    }

    private User resolveWorkspaceMemberByName(String candidate, List<User> members) {
        if (candidate == null || candidate.isBlank()) return null;
        String clean = candidate.replace("@", "").trim().toLowerCase(Locale.ROOT);
        if (clean.isEmpty()) return null;

        List<User> exactFull = members.stream()
                .filter(u -> (u.getFullName() != null && u.getFullName().trim().equalsIgnoreCase(clean))
                        || (u.getDisplayName() != null && u.getDisplayName().trim().equalsIgnoreCase(clean)))
                .toList();
        if (exactFull.size() == 1) return exactFull.get(0);

        List<User> firstMatches = members.stream()
                .filter(u -> {
                    String fn = u.getFullName();
                    if (fn != null && !fn.isBlank()) {
                        String first = fn.trim().split("\\s+")[0];
                        if (first.equalsIgnoreCase(clean)) return true;
                    }
                    String dn = u.getDisplayName();
                    if (dn != null && !dn.isBlank()) {
                        String first = dn.trim().split("\\s+")[0];
                        if (first.equalsIgnoreCase(clean)) return true;
                    }
                    return false;
                })
                .toList();
        return firstMatches.size() == 1 ? firstMatches.get(0) : null;
    }

    private List<Long> resolveMentionedMemberIds(String text, List<User> members) {
        if (text == null || text.isBlank()) return List.of();
        String lower = text.toLowerCase(Locale.ROOT);
        List<Long> matched = new ArrayList<>();
        for (User u : members) {
            String full = u.getFullName() != null ? u.getFullName().trim().toLowerCase(Locale.ROOT) : "";
            String first = !full.isEmpty() ? full.split("\\s+")[0] : "";
            String disp = u.getDisplayName() != null ? u.getDisplayName().trim().toLowerCase(Locale.ROOT) : "";

            boolean hits = (!full.isEmpty() && lower.contains(full))
                    || (!disp.isEmpty() && disp.length() >= 3 && Pattern.compile("\\b" + Pattern.quote(disp) + "\\b").matcher(lower).find())
                    || (!first.isEmpty() && first.length() >= 3 && Pattern.compile("(?:^|[^a-z0-9])@?" + Pattern.quote(first) + "\\b").matcher(lower).find());
            if (hits) {
                matched.add(u.getId());
            }
        }
        return matched;
    }

    private String cleanTaskTitle(String raw) {
        String s = raw.trim().replaceAll("[.!?]+$", "").trim();
        String prev;
        do {
            prev = s;
            s = PAT_TRAILING_TEMPORAL.matcher(s).replaceFirst("").trim();
        } while (!s.equals(prev));
        if (s.isEmpty()) s = raw.trim();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String extractMeetingTitle(String text) {
        Matcher aboutMatcher = PAT_MEETING_ABOUT.matcher(text);
        if (aboutMatcher.find()) {
            String topic = aboutMatcher.group(1).trim().replaceAll("[?.!]+$", "").trim();
            if (!topic.isBlank()) {
                return Character.toUpperCase(topic.charAt(0)) + topic.substring(1);
            }
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("project review")) return "Project Review";
        if (lower.contains("product review")) return "Product Review";
        if (lower.contains("design review")) return "Design Review";
        if (lower.contains("architecture review")) return "Architecture Review";
        if (lower.contains("code review")) return "Code Review";
        if (lower.contains("standup")) return "Team Standup";
        if (lower.contains("sprint review")) return "Sprint Review";
        if (lower.contains("sprint planning")) return "Sprint Planning";
        if (lower.contains("retrospective")) return "Retrospective";
        if (lower.contains("weekly sync")) return "Weekly Sync";
        if (lower.contains("kickoff")) return "Project Kickoff";
        return "Team Meeting";
    }

    private boolean isGenericMeetingTitle(String title) {
        if (title == null || title.isBlank()) return true;
        String lower = title.trim().toLowerCase(Locale.ROOT);
        return lower.equals("team meeting") || lower.equals("meeting") || lower.equals("sync") || lower.equals("call");
    }

    private String buildClarificationPrompt(String title, List<String> missing) {
        String target = isGenericMeetingTitle(title) ? "this meeting" : "\"" + title + "\"";
        if (missing.contains("date") && missing.contains("time")) {
            return "Please specify a date and time to schedule " + target + ".";
        }
        if (missing.contains("date")) {
            return "Please specify a date to schedule " + target + ".";
        }
        if (missing.contains("time")) {
            return "Please specify a time to schedule " + target + ".";
        }
        return "Please confirm the remaining details for " + target + ".";
    }

    private LocalTime[] parseTimeRange(String text) {
        Matcher m = PAT_TIME_RANGE.matcher(text);
        if (!m.find()) return null;
        LocalTime start = ruleAnalyzer.parseLocalTime(m.group(1));
        LocalTime end = ruleAnalyzer.parseLocalTime(m.group(2));
        if (start != null && end != null) {
            return new LocalTime[]{start, end};
        }
        return null;
    }

    private LocalDate anchorDate(Instant createdAt) {
        Instant ref = createdAt != null ? createdAt : Instant.now();
        return ref.atZone(DEFAULT_ZONE).toLocalDate();
    }

    /**
     * Deterministically validates an AI-extracted date against the original message text
     * and anchor date in {@code Asia/Kolkata}, overriding any weekday/calendar mismatch.
     */
    LocalDate validateAndResolveDate(LocalDate aiDate, String messageText, LocalDate anchorDate) {
        LocalDate deterministic = ruleAnalyzer.parseDate(messageText, anchorDate, true);
        DayOfWeek explicitWeekday = ruleAnalyzer.extractExplicitWeekday(messageText);

        if (deterministic != null) {
            if (aiDate == null) {
                return deterministic;
            }
            if (explicitWeekday != null && aiDate.getDayOfWeek() != explicitWeekday) {
                log.info("Overriding AI date {} ({}) with deterministic date {} ({}) for weekday {}",
                        aiDate, aiDate.getDayOfWeek(), deterministic, deterministic.getDayOfWeek(), explicitWeekday);
                return deterministic;
            }
            if (anchorDate != null && aiDate.isBefore(anchorDate) && !deterministic.isBefore(anchorDate)) {
                return deterministic;
            }
            return aiDate;
        }
        return aiDate;
    }

    private String detectPriority(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("urgent") || lower.contains("asap") || lower.contains("critical") || lower.contains("blocker")) {
            return "URGENT";
        }
        if (lower.contains("high priority") || lower.contains("important") || lower.contains("immediately")) {
            return "HIGH";
        }
        if (lower.contains("low priority") || lower.contains("whenever")) {
            return "LOW";
        }
        return "MEDIUM";
    }

    private String normalizePriority(String p) {
        if (p == null) return "MEDIUM";
        String up = p.trim().toUpperCase(Locale.ROOT);
        return Set.of("LOW", "MEDIUM", "HIGH", "URGENT").contains(up) ? up : "MEDIUM";
    }

    private String normalizeTitle(String title) {
        if (title == null) return "";
        return title.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String scopeKey(ActionSuggestion.SourceType sourceType, Channel channel, DirectConversation dm) {
        if (sourceType == ActionSuggestion.SourceType.CHANNEL_MESSAGE && channel != null) {
            return "CH:" + channel.getId();
        }
        if (dm != null) {
            return "DM:" + dm.getId();
        }
        return "WS";
    }

    private String fingerprint(Long workspaceId, String scopeKey, String actionType, Long msgId, String normalizedTitle) {
        String raw = workspaceId + "|" + scopeKey + "|" + actionType + "|" + msgId + "|" + normalizedTitle;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return String.valueOf(raw.hashCode());
        }
    }

    private List<Long> extractValidMsgIds(JsonNode node, List<ContextTurn> turns, Long fallbackId) {
        Set<Long> valid = new HashSet<>();
        for (ContextTurn t : turns) valid.add(t.id());
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        if (node != null && node.isArray()) {
            for (JsonNode n : node) {
                long id = n.asLong(-1);
                if (valid.contains(id)) out.add(id);
            }
        }
        if (out.isEmpty() && fallbackId != null) out.add(fallbackId);
        return new ArrayList<>(out);
    }

    private LocalDate safeParseDate(String iso) {
        if (iso == null || iso.isBlank() || "null".equalsIgnoreCase(iso)) return null;
        try {
            return LocalDate.parse(iso.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private LocalTime safeParseTime(String time) {
        if (time == null || time.isBlank() || "null".equalsIgnoreCase(time)) return null;
        try {
            return LocalTime.parse(time.trim());
        } catch (Exception e) {
            return ruleAnalyzer.parseLocalTime(time);
        }
    }

    private double clampConfidence(double c) {
        return Math.max(0.0, Math.min(1.0, c));
    }

    private String displayNameOf(User user) {
        if (user == null) return "Unknown";
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName().trim();
        if (user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        return user.getEmail();
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }

    private record ContextTurn(Long id, User sender, String content, Instant createdAt) {}
}


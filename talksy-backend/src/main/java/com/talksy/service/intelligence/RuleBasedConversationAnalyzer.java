package com.talksy.service.intelligence;

import com.talksy.entity.ConversationInsight;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.springframework.stereotype.Component;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/**
 * Deterministic, rule-based conversation analyzer.
 *
 * <p><strong>This is NOT a machine-learning model, LLM, or generative AI.</strong>
 * It applies regular-expression patterns and Java date/time utilities to detect
 * actionable content in short message texts.
 *
 * <h2>Supported extraction patterns</h2>
 * <h3>TASK detection</h3>
 * <ul>
 *   <li>"[Name], please &lt;verb&gt; ..."  — high confidence when name matches a workspace member</li>
 *   <li>"I will / we need to / need to / please / must / should &lt;verb&gt; ..." — medium confidence</li>
 *   <li>"finish / complete / submit / send / prepare / deliver / implement &lt;thing&gt; by &lt;date&gt;" — medium</li>
 * </ul>
 *
 * <h3>MEETING detection</h3>
 * <ul>
 *   <li>"[the] &lt;meeting|call|standup|sync|review|demo|retrospective&gt; is &lt;time-ref&gt;"</li>
 *   <li>"[let's] meet / join / schedule &lt;date&gt;"</li>
 * </ul>
 *
 * <h3>EVENT detection (Phase 5A Step 2)</h3>
 * <ul>
 *   <li>"The product launch is scheduled for Friday."</li>
 *   <li>"Our department presentation is on November 12."</li>
 *   <li>"The workshop will take place tomorrow at 10 AM."</li>
 * </ul>
 *
 * <h3>DEADLINE detection (Phase 5A Step 2)</h3>
 * <ul>
 *   <li>"The final submission deadline is Friday."</li>
 *   <li>"All documents must be submitted before October 28."</li>
 *   <li>"The project deadline is November 10 at 5 PM."</li>
 *   <li>"The review is due tomorrow."</li>
 * </ul>
 *
 * <h3>DECISION detection</h3>
 * <ul>
 *   <li>"we decided / team decided / agreed to / agreed that / going with ..."</li>
 * </ul>
 *
 * <h3>Date parsing</h3>
 * Supported relative expressions: today, tomorrow, this [weekday], next [weekday],
 * explicit weekday names (Monday–Sunday), and calendar dates like "October 28",
 * "28 October", "2026-10-28", "10/28/2026".
 *
 * <h3>Limitations</h3>
 * <ul>
 *   <li>Only English-language messages.</li>
 *   <li>Multi-sentence messages: each sentence is analyzed independently.</li>
 *   <li>Relative dates are resolved against the configured timezone (default Asia/Kolkata).</li>
 *   <li>Assignee resolution by first name only — if ambiguous, assignee is left null.</li>
 *   <li>Past dates are preserved as-is (useful for context) but not converted to reminders.</li>
 *   <li>Vague time expressions ("soon", "ASAP") are never guessed; date/time is left null.</li>
 * </ul>
 */
@Component
public class RuleBasedConversationAnalyzer implements ConversationAnalyzer {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");

    // -------------------------------------------------------------------------
    // Task-trigger patterns
    // -------------------------------------------------------------------------

    /** High-confidence: direct address — "Alice, please submit the report by Friday" */
    private static final Pattern PAT_DIRECT_ADDRESS = Pattern.compile(
            "^([A-Z][a-z]+),?\\s+please\\s+(.+)", Pattern.CASE_INSENSITIVE);

    /** High-confidence: first-person commitment — "I will prepare the deck by Oct 28" */
    private static final Pattern PAT_I_WILL = Pattern.compile(
            "\\bI(?:'ll| will)\\s+(.+)", Pattern.CASE_INSENSITIVE);

    /** Medium-confidence: team directive */
    private static final Pattern PAT_WE_NEED = Pattern.compile(
            "\\b(?:we need to|we have to|need to|please|must|should)\\s+(.+)", Pattern.CASE_INSENSITIVE);

    /** Action verbs that strongly indicate a task */
    private static final Pattern PAT_ACTION_VERB = Pattern.compile(
            "\\b(?:finish|complete|submit|send|prepare|deliver|implement|write|create|review|fix|update|deploy|test|build|launch|upload|schedule|book|arrange|confirm|check|finalize|finalise|approve|sign|publish|release)\\b",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // Meeting patterns (scheduled collaboration between people)
    // -------------------------------------------------------------------------

    private static final Pattern PAT_MEETING_KEYWORDS = Pattern.compile(
            "\\b(?:meeting|call|standup|stand-up|sync|review|demo|retrospective|retro|session|interview|one-on-one|1:1)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_MEETING_SENTENCE = Pattern.compile(
            "(?:(?:the|a|our)\\s+)?(?:meeting|call|standup|stand-up|sync|review|demo|retrospective|session|interview)\\s+(?:is|will be|scheduled for|at|on)\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_LETS_MEET = Pattern.compile(
            "\\b(?:let'?s|let us)\\s+(?:meet|join|schedule|have a call|catch up)(?:\\s+(.+))?",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // EVENT patterns (one-time occurrences, not scheduled meetings between people)
    // -------------------------------------------------------------------------

    /** Noun phrases that signal a calendar event rather than a meeting or deadline */
    private static final Pattern PAT_EVENT_KEYWORDS = Pattern.compile(
            "\\b(?:launch|release|announcement|conference|summit|hackathon|webinar|presentation|ceremony|event|milestone|go-live|rollout|training|workshop)\\b",
            Pattern.CASE_INSENSITIVE);

    /**
     * Event sentence: "The product launch is scheduled for Friday."
     * "Our department presentation is on November 12."
     * "The workshop will take place tomorrow at 10 AM."
     *
     * Two patterns:
     *   A) &lt;event-noun&gt; is/will be scheduled for/planned for/on/at &lt;date&gt;
     *   B) &lt;event-noun&gt; will take place / takes place / is happening &lt;date&gt;
     */
    private static final Pattern PAT_EVENT_SENTENCE = Pattern.compile(
            "(?:launch|release|announcement|conference|summit|hackathon|webinar|presentation|ceremony|milestone|go-live|rollout|training|workshop)" +
            "\\s+(?:is|will be|has been|are)\\s+" +
            "(?:scheduled for|planned for|happening on|taking place on|set for|on|at)",
            Pattern.CASE_INSENSITIVE);

    /** "will take place" / "takes place" / "is happening" variant */
    private static final Pattern PAT_EVENT_TAKES_PLACE = Pattern.compile(
            "(?:launch|release|announcement|conference|summit|hackathon|webinar|presentation|ceremony|milestone|rollout|training|workshop)" +
            "\\s+(?:will take place|takes place|is happening|will happen)",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // DEADLINE patterns (explicit deadline statements, separate from task creation)
    // -------------------------------------------------------------------------

    /**
     * Explicit deadline keyword sentences:
     * "The final submission deadline is Friday."
     * "The project deadline is November 10 at 5 PM."
     */
    private static final Pattern PAT_DEADLINE_KEYWORD = Pattern.compile(
            "\\b(?:deadline|due date|submission date|cutoff|cut-off)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_DEADLINE_SENTENCE = Pattern.compile(
            "(?:the|this|our|a)?\\s*(?:final\\s+|project\\s+|submission\\s+|report\\s+)?(?:deadline|due date|submission date|cutoff)\\s+(?:is|will be|has been set to|has been moved to)\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    /**
     * "due by" / "due on" / "due tomorrow":
     * "The review is due tomorrow."
     */
    private static final Pattern PAT_DUE_DATE = Pattern.compile(
            "\\b(?:is|are|will be)\\s+due\\s+(?:by|on|before|at)?\\s*(.+)",
            Pattern.CASE_INSENSITIVE);

    /**
     * "must be submitted before / by October 28"
     * "all documents must be submitted before October 28"
     */
    private static final Pattern PAT_MUST_SUBMIT_BY = Pattern.compile(
            "\\b(?:must|should|need to)\\s+be\\s+(?:submitted|delivered|completed|filed|sent|returned|reviewed)\\s+(?:by|before|no later than)\\s+(.+)",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // Decision patterns
    // -------------------------------------------------------------------------

    private static final Pattern PAT_DECISION = Pattern.compile(
            "\\b(?:we decided|team decided|it was decided|we agreed|team agreed|agreed to|going with|we'?re going with|we chose|we have decided)\\b(.+)",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // Date/Time patterns
    // -------------------------------------------------------------------------

    /** "by Friday", "before Monday", "on Friday", "this upcoming Sunday", "upcoming Sunday", "next Monday" */
    private static final Pattern PAT_BY_WEEKDAY = Pattern.compile(
            "\\b(by|before|on|this\\s+upcoming|this\\s+coming|this|upcoming|coming|next|for|is)\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Standalone weekday reference such as "Thursday at 10 AM" */
    private static final Pattern PAT_BARE_WEEKDAY = Pattern.compile(
            "\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
            Pattern.CASE_INSENSITIVE);

    /** "day after tomorrow", "today", "tomorrow" */
    private static final Pattern PAT_DAY_AFTER_TOMORROW = Pattern.compile(
            "\\bday\\s+after\\s+tomorrow\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_TODAY_TOMORROW = Pattern.compile(
            "\\b(today|tomorrow)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_COMING_WEEKEND = Pattern.compile(
            "\\b(?:this|coming|upcoming)\\s+weekend\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern PAT_NEXT_WEEK = Pattern.compile(
            "\\bnext\\s+week\\b", Pattern.CASE_INSENSITIVE);

    /** "October 28", "28 October", "Oct 28" */
    private static final Pattern PAT_MONTH_DAY = Pattern.compile(
            "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b" +
            "|\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\b",
            Pattern.CASE_INSENSITIVE);

    /** ISO date 2026-10-28 */
    private static final Pattern PAT_ISO_DATE = Pattern.compile(
            "\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");

    /** US date 10/28/2026 */
    private static final Pattern PAT_US_DATE = Pattern.compile(
            "\\b(\\d{1,2})/(\\d{1,2})/(\\d{4})\\b");

    /** Time: "5 PM", "5:30 PM", "17:30", "3pm" */
    private static final Pattern PAT_TIME = Pattern.compile(
            "\\b(\\d{1,2})(?::(\\d{2}))?\\s*([AP]M)\\b|\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b",
            Pattern.CASE_INSENSITIVE);

    // -------------------------------------------------------------------------
    // Dependencies (needed for assignee resolution)
    // -------------------------------------------------------------------------

    private final UserRepository userRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;

    /** Injectable clock — use a fixed clock in tests for deterministic date resolution. */
    private Clock clock = Clock.systemDefaultZone();

    public RuleBasedConversationAnalyzer(UserRepository userRepository,
                                         WorkspaceMembershipRepository workspaceMembershipRepository) {
        this.userRepository = userRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
    }

    /** For test injection of a fixed clock. */
    public void setClock(Clock clock) {
        this.clock = clock;
    }

    // -------------------------------------------------------------------------
    // Main entry point
    // -------------------------------------------------------------------------

    @Override
    public List<AnalysisResult> analyze(String content, User sender, Workspace workspace) {
        if (content == null || content.isBlank()) return List.of();

        String trimmed = content.trim();
        List<AnalysisResult> results = new ArrayList<>();

        // Split on sentence boundaries and analyze each sentence
        String[] sentences = trimmed.split("(?<=[.!?])\\s+");
        for (String sentence : sentences) {
            results.addAll(analyzeSentence(sentence, sender, workspace));
        }

        // Whole-message pass for multi-sentence decisions/meetings not split cleanly
        if (results.isEmpty()) {
            results.addAll(analyzeSentence(trimmed, sender, workspace));
        }

        return List.copyOf(results);
    }

    // -------------------------------------------------------------------------
    // Per-sentence analysis — checked in priority order
    // -------------------------------------------------------------------------

    private List<AnalysisResult> analyzeSentence(String sentence, User sender, Workspace workspace) {
        List<AnalysisResult> results = new ArrayList<>();

        // 1. Decision (exclusive — if we find a decision don't also extract tasks)
        Matcher decisionMatcher = PAT_DECISION.matcher(sentence);
        if (decisionMatcher.find()) {
            String body = decisionMatcher.group(1) != null ? decisionMatcher.group(1).trim() : sentence;
            results.add(new AnalysisResult(
                    ConversationInsight.InsightType.DECISION,
                    truncate("Decision: " + body, 490),
                    sentence, sentence,
                    null, null, null,
                    0.85, ConversationInsight.ConfidenceLabel.HIGH));
            return results;
        }

        // 2. Explicit deadline (before meeting/task so "deadline by Friday" → DEADLINE not TASK)
        AnalysisResult deadlineResult = tryExtractDeadline(sentence);
        if (deadlineResult != null) {
            results.add(deadlineResult);
            return results;
        }

        // 3. Event (scheduled occurrence, not a meeting between people)
        AnalysisResult eventResult = tryExtractEvent(sentence);
        if (eventResult != null) {
            results.add(eventResult);
            return results;
        }

        // 4. Meeting
        Matcher meetingMatcher = PAT_MEETING_SENTENCE.matcher(sentence);
        Matcher letsMeetMatcher = PAT_LETS_MEET.matcher(sentence);
        if (meetingMatcher.find() || (PAT_MEETING_KEYWORDS.matcher(sentence).find() && letsMeetMatcher.find())) {
            LocalDate date = parseDate(sentence);
            String time = parseTime(sentence);
            double score = (date != null) ? 0.85 : 0.65;
            results.add(new AnalysisResult(
                    ConversationInsight.InsightType.MEETING,
                    truncate("Meeting: " + sentence, 490),
                    sentence, sentence,
                    null, date, time,
                    score,
                    score >= 0.80 ? ConversationInsight.ConfidenceLabel.HIGH : ConversationInsight.ConfidenceLabel.MEDIUM));
            return results;
        }

        // 5. Direct address task (high-confidence)
        Matcher addressMatcher = PAT_DIRECT_ADDRESS.matcher(sentence);
        if (addressMatcher.find()) {
            String candidateName = addressMatcher.group(1);
            String verb = addressMatcher.group(2);
            User resolvedAssignee = resolveAssigneeByFirstName(candidateName, workspace);

            LocalDate date = parseDate(verb);
            String time = parseTime(verb);
            double score = resolvedAssignee != null ? 0.92 : 0.70;

            results.add(new AnalysisResult(
                    ConversationInsight.InsightType.TASK,
                    truncate(capitalize(verb), 490),
                    sentence, sentence,
                    resolvedAssignee, date, time,
                    score,
                    score >= 0.80 ? ConversationInsight.ConfidenceLabel.HIGH : ConversationInsight.ConfidenceLabel.MEDIUM));
            return results;
        }

        // 6. First-person commitment (high-confidence TASK for sender)
        Matcher iWillMatcher = PAT_I_WILL.matcher(sentence);
        if (iWillMatcher.find()) {
            String verb = iWillMatcher.group(1);
            if (PAT_ACTION_VERB.matcher(verb).find()) {
                LocalDate date = parseDate(verb);
                String time = parseTime(verb);
                results.add(new AnalysisResult(
                        ConversationInsight.InsightType.TASK,
                        truncate(capitalize(verb), 490),
                        sentence, sentence,
                        sender,   // "I will" → assignee is the sender
                        date, time,
                        0.88, ConversationInsight.ConfidenceLabel.HIGH));
                return results;
            }
        }

        // 7. Team directive (medium-confidence TASK, no guaranteed assignee)
        Matcher weNeedMatcher = PAT_WE_NEED.matcher(sentence);
        if (weNeedMatcher.find()) {
            String verb = weNeedMatcher.group(1);
            if (PAT_ACTION_VERB.matcher(sentence).find()) {
                LocalDate date = parseDate(sentence);
                String time = parseTime(sentence);
                double score = date != null ? 0.65 : 0.50;
                results.add(new AnalysisResult(
                        ConversationInsight.InsightType.TASK,
                        truncate(capitalize(verb), 490),
                        sentence, sentence,
                        null,   // team directive: no individual owner
                        date, time,
                        score,
                        score >= 0.60 ? ConversationInsight.ConfidenceLabel.MEDIUM : ConversationInsight.ConfidenceLabel.LOW));
                return results;
            }
        }

        return results;
    }

    // -------------------------------------------------------------------------
    // DEADLINE extraction
    // -------------------------------------------------------------------------

    /**
     * Tries to extract a DEADLINE insight from the sentence.
     * Returns null if no deadline pattern matches.
     *
     * <p>Deadline examples:
     * <ul>
     *   <li>"The final submission deadline is Friday."</li>
     *   <li>"All documents must be submitted before October 28."</li>
     *   <li>"The project deadline is November 10 at 5 PM."</li>
     *   <li>"The review is due tomorrow."</li>
     * </ul>
     *
     * <p>Confidence: HIGH when a date is resolved, MEDIUM otherwise.
     * We never invent a date; confidence stays MEDIUM (0.72) when
     * a deadline keyword is present but the date cannot be parsed.
     */
    private AnalysisResult tryExtractDeadline(String sentence) {
        // Pattern A: explicit "deadline is / due date is"
        Matcher kwMatcher = PAT_DEADLINE_KEYWORD.matcher(sentence);
        if (kwMatcher.find()) {
            LocalDate date = parseDate(sentence);
            String time = parseTime(sentence);
            double score = date != null ? 0.88 : 0.72;
            return new AnalysisResult(
                    ConversationInsight.InsightType.DEADLINE,
                    truncate("Deadline: " + sentence, 490),
                    sentence, sentence,
                    null, date, time,
                    score,
                    score >= 0.80 ? ConversationInsight.ConfidenceLabel.HIGH : ConversationInsight.ConfidenceLabel.MEDIUM);
        }

        // Pattern B: "is due by/on/tomorrow"
        Matcher dueMatcher = PAT_DUE_DATE.matcher(sentence);
        if (dueMatcher.find()) {
            String dateFragment = dueMatcher.group(1);
            LocalDate date = parseDate(dateFragment);
            String time = parseTime(dateFragment);
            if (date != null) {
                return new AnalysisResult(
                        ConversationInsight.InsightType.DEADLINE,
                        truncate("Deadline: " + sentence, 490),
                        sentence, sentence,
                        null, date, time,
                        0.85, ConversationInsight.ConfidenceLabel.HIGH);
            }
            // "due" present but date not parseable — could be vague phrasing, skip
        }

        // Pattern C: "must be submitted by October 28"
        Matcher mustSubmitMatcher = PAT_MUST_SUBMIT_BY.matcher(sentence);
        if (mustSubmitMatcher.find()) {
            String dateFragment = mustSubmitMatcher.group(1);
            LocalDate date = parseDate(dateFragment);
            String time = parseTime(dateFragment);
            double score = date != null ? 0.88 : 0.65;
            if (score >= 0.65) {
                return new AnalysisResult(
                        ConversationInsight.InsightType.DEADLINE,
                        truncate("Deadline: " + sentence, 490),
                        sentence, sentence,
                        null, date, time,
                        score,
                        score >= 0.80 ? ConversationInsight.ConfidenceLabel.HIGH : ConversationInsight.ConfidenceLabel.MEDIUM);
            }
        }

        return null;
    }

    // -------------------------------------------------------------------------
    // EVENT extraction
    // -------------------------------------------------------------------------

    /**
     * Tries to extract an EVENT insight from the sentence.
     * Returns null if no event pattern matches.
     *
     * <p>Events are distinct from meetings (no participant coordination)
     * and from deadlines (no submission requirement).
     *
     * <p>Confidence rules:
     * <ul>
     *   <li>Event keyword + "scheduled for/on" + resolved date → HIGH (0.85)</li>
     *   <li>Event keyword + "will take place" + resolved date → HIGH (0.83)</li>
     *   <li>Event keyword + date but no "scheduled" framing → MEDIUM (0.70)</li>
     *   <li>Event keyword only, no date → LOW (0.55) — stored but not actioned</li>
     * </ul>
     *
     * <p>We never fabricate attendees or calendar bookings.
     */
    private AnalysisResult tryExtractEvent(String sentence) {
        // Must contain an event keyword — this guards against false positives
        if (!PAT_EVENT_KEYWORDS.matcher(sentence).find()) return null;

        // Pattern A: "launch is scheduled for / is on ..."
        // Pattern B: "launch will take place ..."
        boolean matchesScheduled = PAT_EVENT_SENTENCE.matcher(sentence).find();
        boolean matchesTakesPlace = PAT_EVENT_TAKES_PLACE.matcher(sentence).find();

        if (matchesScheduled || matchesTakesPlace) {
            LocalDate date = parseDate(sentence);
            String time = parseTime(sentence);
            double score = date != null ? 0.85 : 0.65;
            return new AnalysisResult(
                    ConversationInsight.InsightType.EVENT,
                    truncate("Event: " + sentence, 490),
                    sentence, sentence,
                    null, date, time,
                    score,
                    score >= 0.80 ? ConversationInsight.ConfidenceLabel.HIGH : ConversationInsight.ConfidenceLabel.MEDIUM);
        }

        // Event keyword + date but less structured
        LocalDate date = parseDate(sentence);
        if (date != null) {
            String time = parseTime(sentence);
            return new AnalysisResult(
                    ConversationInsight.InsightType.EVENT,
                    truncate("Event: " + sentence, 490),
                    sentence, sentence,
                    null, date, time,
                    0.70, ConversationInsight.ConfidenceLabel.MEDIUM);
        }

        // Event keyword without a date — LOW confidence, stored for review only
        return new AnalysisResult(
                ConversationInsight.InsightType.EVENT,
                truncate("Event: " + sentence, 490),
                sentence, sentence,
                null, null, null,
                0.50, ConversationInsight.ConfidenceLabel.LOW);
    }

    // -------------------------------------------------------------------------
    // Date parsing
    // -------------------------------------------------------------------------

    /**
     * Returns a {@link LocalDate} resolved from the text, or {@code null} when
     * no date can be confidently determined.
     */
    public LocalDate parseDate(String text) {
        LocalDate today = LocalDate.now(clock.withZone(DEFAULT_ZONE));
        return parseDate(text, today, false);
    }

    /**
     * Resolves a date relative to an explicit {@code anchorDate} (typically the message's
     * creation date in the workspace timezone).
     */
    public LocalDate parseDate(String text, LocalDate anchorDate, boolean allowBareWeekday) {
        if (text == null) return null;
        LocalDate today = anchorDate != null ? anchorDate : LocalDate.now(clock.withZone(DEFAULT_ZONE));

        // ISO date
        Matcher iso = PAT_ISO_DATE.matcher(text);
        if (iso.find()) {
            try {
                return LocalDate.of(
                        Integer.parseInt(iso.group(1)),
                        Integer.parseInt(iso.group(2)),
                        Integer.parseInt(iso.group(3)));
            } catch (DateTimeException ignored) {}
        }

        // US date
        Matcher us = PAT_US_DATE.matcher(text);
        if (us.find()) {
            try {
                return LocalDate.of(
                        Integer.parseInt(us.group(3)),
                        Integer.parseInt(us.group(1)),
                        Integer.parseInt(us.group(2)));
            } catch (DateTimeException ignored) {}
        }

        // Month-Day  ("October 28", "28 October")
        Matcher md = PAT_MONTH_DAY.matcher(text);
        if (md.find()) {
            try {
                String monthStr = md.group(1) != null ? md.group(1) : md.group(4);
                int day          = md.group(2) != null ? Integer.parseInt(md.group(2)) : Integer.parseInt(md.group(3));
                int month = parseMonthName(monthStr);
                if (month > 0) {
                    int year = today.getYear();
                    LocalDate candidate = LocalDate.of(year, month, day);
                    if (candidate.isBefore(today)) candidate = candidate.plusYears(1);
                    return candidate;
                }
            } catch (DateTimeException ignored) {}
        }

        // day after tomorrow / today / tomorrow
        if (PAT_DAY_AFTER_TOMORROW.matcher(text).find()) {
            return today.plusDays(2);
        }
        Matcher tt = PAT_TODAY_TOMORROW.matcher(text);
        if (tt.find()) {
            return "tomorrow".equalsIgnoreCase(tt.group(1)) ? today.plusDays(1) : today;
        }

        // by/on/this/this upcoming/upcoming/next weekday
        Matcher wd = PAT_BY_WEEKDAY.matcher(text);
        if (wd.find()) {
            String qualifier = wd.group(1).toLowerCase(Locale.ROOT).trim();
            String weekdayName = wd.group(2);
            boolean isNext = qualifier.equals("next");
            return resolveWeekday(weekdayName, isNext, today);
        }

        if (PAT_COMING_WEEKEND.matcher(text).find()) {
            return resolveWeekday("SATURDAY", false, today);
        }

        if (PAT_NEXT_WEEK.matcher(text).find()) {
            return resolveWeekday("MONDAY", false, today);
        }

        if (allowBareWeekday) {
            Matcher bare = PAT_BARE_WEEKDAY.matcher(text);
            if (bare.find()) {
                return resolveWeekday(bare.group(1), false, today);
            }
        }

        return null;
    }

    /**
     * Extracts an explicitly mentioned {@link DayOfWeek} from the text, or {@code null} if none.
     */
    public DayOfWeek extractExplicitWeekday(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher wd = PAT_BY_WEEKDAY.matcher(text);
        if (wd.find()) {
            try {
                return DayOfWeek.valueOf(wd.group(2).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {}
        }
        Matcher bare = PAT_BARE_WEEKDAY.matcher(text);
        if (bare.find()) {
            try {
                return DayOfWeek.valueOf(bare.group(1).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {}
        }
        return null;
    }

    public LocalTime parseLocalTime(String text) {
        String normalized = parseTime(text);
        if (normalized == null) return null;
        try {
            return LocalTime.parse(normalized);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /**
     * Returns a normalised time string (e.g. "17:00", "09:30") or {@code null}.
     */
    public String parseTime(String text) {
        if (text == null) return null;
        Matcher m = PAT_TIME.matcher(text);
        if (!m.find()) return null;

        if (m.group(3) != null) {
            // "5 PM", "5:30 PM"
            int hour = Integer.parseInt(m.group(1));
            int minute = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            boolean pm = m.group(3).equalsIgnoreCase("PM");
            if (pm && hour != 12) hour += 12;
            if (!pm && hour == 12) hour = 0;
            return String.format("%02d:%02d", hour, minute);
        } else {
            // "17:30"
            return String.format("%s:%s", m.group(4), m.group(5));
        }
    }

    // -------------------------------------------------------------------------
    // Assignee resolution
    // -------------------------------------------------------------------------

    /**
     * Attempts to resolve a first name against workspace members.
     * Returns null if ambiguous (multiple matches) or not found.
     */
    public User resolveAssigneeByFirstName(String firstName, Workspace workspace) {
        if (firstName == null || firstName.isBlank()) return null;
        List<User> members = userRepository.findAll().stream()
                .filter(u -> workspaceMembershipRepository.existsByWorkspaceIdAndUserId(
                        workspace.getId(), u.getId()))
                .filter(u -> {
                    String fn = u.getFullName();
                    if (fn == null) return false;
                    String first = fn.split("\\s+")[0];
                    return first.equalsIgnoreCase(firstName);
                })
                .toList();
        return members.size() == 1 ? members.get(0) : null; // ambiguous → null
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private LocalDate resolveWeekday(String weekdayName, boolean next, LocalDate today) {
        DayOfWeek target;
        try {
            target = DayOfWeek.valueOf(weekdayName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
        int daysUntil = target.getValue() - today.getDayOfWeek().getValue();
        if (daysUntil <= 0 || next) daysUntil += 7;
        return today.plusDays(daysUntil);
    }

    private int parseMonthName(String name) {
        return switch (name.toLowerCase(Locale.ROOT).substring(0, 3)) {
            case "jan" -> 1;  case "feb" -> 2;  case "mar" -> 3;
            case "apr" -> 4;  case "may" -> 5;  case "jun" -> 6;
            case "jul" -> 7;  case "aug" -> 8;  case "sep" -> 9;
            case "oct" -> 10; case "nov" -> 11; case "dec" -> 12;
            default -> -1;
        };
    }

    private String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }
}

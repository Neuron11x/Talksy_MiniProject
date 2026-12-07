package com.talksy.service.intelligence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ConversationInsightDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Extracts and enhances meeting Conversation Intelligence insights using the Groq API.
 *
 * <p>Preserves existing deterministic insights while using Groq to detect nuanced tasks,
 * decisions, milestones/events, and follow-up commitments directly from meeting transcript segments.
 *
 * <p>All insights are linked to their source transcript segment, speaker attribution is preserved,
 * duplicate fingerprints prevent re-insertion on repeated calls, and high-confidence tasks
 * automatically create linked Task entities.
 */
@Service
public class GroqConversationInsightService {

    private static final Logger log = LoggerFactory.getLogger(GroqConversationInsightService.class);

    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";
    private static final double AUTO_TASK_THRESHOLD = 0.80;

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${groq.model:openai/gpt-oss-20b}")
    private String groqModel;

    private final MeetingRepository meetingRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final TranscriptRepository transcriptRepository;
    private final TranscriptSegmentRepository segmentRepository;
    private final TranscriptSpeakerMappingRepository mappingRepository;
    private final ConversationInsightRepository insightRepository;
    private final InsightPersistenceHelper persistenceHelper;
    private final ConversationInsightQueryService insightQueryService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Autowired
    public GroqConversationInsightService(
            MeetingRepository meetingRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            TranscriptRepository transcriptRepository,
            TranscriptSegmentRepository segmentRepository,
            @Autowired(required = false) TranscriptSpeakerMappingRepository mappingRepository,
            ConversationInsightRepository insightRepository,
            InsightPersistenceHelper persistenceHelper,
            ConversationInsightQueryService insightQueryService,
            UserRepository userRepository,
            ObjectMapper objectMapper) {
        this.meetingRepository = meetingRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.transcriptRepository = transcriptRepository;
        this.segmentRepository = segmentRepository;
        this.mappingRepository = mappingRepository;
        this.insightRepository = insightRepository;
        this.persistenceHelper = persistenceHelper;
        this.insightQueryService = insightQueryService;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(60_000);
        this.restTemplate = new RestTemplate(factory);
    }

    public boolean isGroqAvailable() {
        return groqApiKey != null && !groqApiKey.isBlank();
    }

    public String getGroqModel() {
        return groqModel;
    }

    /**
     * Generates and persists AI-extracted conversation insights for a meeting.
     * Deduplicates against existing insights so calling repeatedly is safe.
     */
    @Transactional
    public List<ConversationInsightDto> generateAndPersistMeetingInsights(
            Long workspaceId, Long meetingId, User currentUser) {

        Meeting meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> new ResourceNotFoundException("Meeting", "id", meetingId));

        if (!meeting.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Meeting", "id", meetingId);
        }

        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: not a member of workspace " + workspaceId);
        }

        List<Transcript> transcripts = transcriptRepository.findByMeetingIdOrderByCreatedAtDesc(meetingId);
        if (transcripts.isEmpty()) {
            return insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meetingId)
                    .stream().map(insightQueryService::toDto).toList();
        }

        Transcript transcript = transcripts.get(0);
        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(transcript.getId());
        if (segments.isEmpty()) {
            return insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meetingId)
                    .stream().map(insightQueryService::toDto).toList();
        }

        if (!isGroqAvailable()) {
            log.info("Groq API key not configured; skipping Groq insight enhancement for meeting {}", meetingId);
            return insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meetingId)
                    .stream().map(insightQueryService::toDto).toList();
        }

        // Call Groq to extract insights
        extractAndPersistGroqInsights(meeting, transcript, segments, currentUser);

        // Return all persisted insights for this meeting
        return insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meetingId)
                .stream().map(insightQueryService::toDto).toList();
    }

    /**
     * Enhances transcript segments with Groq-extracted insights.
     */
    public void extractAndPersistGroqInsights(
            Meeting meeting, Transcript transcript, List<TranscriptSegment> segments, User currentUser) {

        if (!isGroqAvailable() || segments.isEmpty()) return;

        Workspace workspace = meeting.getWorkspace();

        // Build speaker display-name lookup
        Map<String, String> speakerNames = new HashMap<>();
        if (mappingRepository != null) {
            List<TranscriptSpeakerMapping> mappings = mappingRepository.findByTranscriptId(transcript.getId());
            for (TranscriptSpeakerMapping m : mappings) {
                speakerNames.put(m.getSpeakerLabel(), m.resolveDisplayName());
            }
        }

        // Build segment text representation
        StringBuilder sb = new StringBuilder();
        Map<Integer, TranscriptSegment> seqToSegment = new HashMap<>();
        for (TranscriptSegment seg : segments) {
            int seq = seg.getSequenceOrder() != null ? seg.getSequenceOrder() : 1;
            seqToSegment.put(seq, seg);
            String speaker = seg.getSpeakerLabel();
            if (speaker != null && speakerNames.containsKey(speaker)) {
                speaker = speakerNames.get(speaker);
            } else if (speaker == null || speaker.isBlank()) {
                speaker = "Speaker";
            }
            sb.append("[Segment ").append(seq).append("] ")
              .append(speaker).append(": ")
              .append(seg.getContent()).append("\n");
        }

        String prompt = buildInsightsPrompt(meeting.getTitle(), sb.toString());

        try {
            List<Map<String, Object>> extracted = callGroqForInsights(prompt);
            log.info("Groq returned {} candidate insights for meeting {}", extracted.size(), meeting.getId());

            for (Map<String, Object> item : extracted) {
                persistExtractedInsight(workspace, meeting, item, seqToSegment, segments, currentUser);
            }
        } catch (Exception e) {
            log.error("Groq insights extraction failed for meeting {}: {}", meeting.getId(), e.getMessage());
            throw new RuntimeException("Groq insights extraction failed: " + e.getMessage(), e);
        }
    }

    private void persistExtractedInsight(
            Workspace workspace,
            Meeting meeting,
            Map<String, Object> item,
            Map<Integer, TranscriptSegment> seqToSegment,
            List<TranscriptSegment> allSegments,
            User currentUser) {

        String rawType = String.valueOf(item.getOrDefault("type", "TASK")).toUpperCase().trim();
        ConversationInsight.InsightType insightType;
        try {
            insightType = ConversationInsight.InsightType.valueOf(rawType);
        } catch (IllegalArgumentException e) {
            insightType = ConversationInsight.InsightType.TASK;
        }

        String title = String.valueOf(item.getOrDefault("title", "Action Item")).trim();
        if (title.isBlank()) return;
        if (title.length() > 500) title = title.substring(0, 497) + "...";

        String detail = item.get("detail") != null ? String.valueOf(item.get("detail")).trim() : null;
        String sourceQuote = item.get("source_quote") != null ? String.valueOf(item.get("source_quote")).trim() : null;

        // Match to source segment
        Integer seq = parseInteger(item.get("segment_sequence"));
        TranscriptSegment matchedSegment = null;
        if (seq != null && seqToSegment.containsKey(seq)) {
            matchedSegment = seqToSegment.get(seq);
        } else if (sourceQuote != null && !sourceQuote.isBlank()) {
            for (TranscriptSegment s : allSegments) {
                if (s.getContent() != null && s.getContent().toLowerCase().contains(sourceQuote.toLowerCase().trim())) {
                    matchedSegment = s;
                    break;
                }
            }
        }
        if (matchedSegment == null && !allSegments.isEmpty()) {
            matchedSegment = allSegments.get(0);
        }

        int sequenceOrder = matchedSegment != null && matchedSegment.getSequenceOrder() != null
                ? matchedSegment.getSequenceOrder() : 1;

        // Compute idempotency fingerprint
        String quoteOrTitle = (sourceQuote != null && !sourceQuote.isBlank()) ? sourceQuote : title;
        String fingerprint = TranscriptService.computeMeetingFingerprint(
                workspace.getId(), meeting.getId(), sequenceOrder, insightType.name(), quoteOrTitle);

        if (insightRepository.existsByWorkspaceIdAndContentFingerprint(workspace.getId(), fingerprint)) {
            log.debug("Duplicate fingerprint for meeting {} segment {} type {} — skipping",
                    meeting.getId(), sequenceOrder, insightType);
            return;
        }

        // Confidence
        double conf = parseDouble(item.get("confidence"), 0.85);
        ConversationInsight.ConfidenceLabel confLabel = conf >= AUTO_TASK_THRESHOLD
                ? ConversationInsight.ConfidenceLabel.HIGH
                : (conf >= 0.60 ? ConversationInsight.ConfidenceLabel.MEDIUM : ConversationInsight.ConfidenceLabel.LOW);

        // Optional date/time
        LocalDate date = parseDate(item.get("due_date"));
        String time = item.get("due_time") != null ? String.valueOf(item.get("due_time")) : null;

        // Optional assignee resolution
        User resolvedAssignee = resolveAssignee(item.get("suggested_owner"), workspace.getId());

        ConversationInsight insight = new ConversationInsight();
        insight.setWorkspace(workspace);
        insight.setInsightType(insightType);
        insight.setTitle(title);
        insight.setDetail(detail);
        insight.setSourceQuote(sourceQuote != null ? sourceQuote : (matchedSegment != null ? matchedSegment.getContent() : title));
        insight.setAssignee(resolvedAssignee);
        insight.setEventDate(date);
        insight.setEventTime(time);
        insight.setConfidenceScore(BigDecimal.valueOf(conf));
        insight.setConfidenceLabel(confLabel);
        insight.setSourceType(ConversationInsight.SourceType.MEETING_TRANSCRIPT);
        insight.setSourceMeeting(meeting);
        insight.setSourceTranscriptSegment(matchedSegment);
        insight.setContentFingerprint(fingerprint);
        insight.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);

        Task task = null;
        if (insightType == ConversationInsight.InsightType.TASK && conf >= AUTO_TASK_THRESHOLD) {
            task = new Task();
            task.setWorkspace(workspace);
            task.setTitle(title);
            task.setDescription(detail != null ? detail : title);
            task.setStatus("PENDING");
            task.setPriority("MEDIUM");
            task.setAssignee(resolvedAssignee != null ? resolvedAssignee : currentUser);
            task.setCreator(currentUser);
            task.setDueDate(date);
            task.setDueTime(time);
            task.setChannelTag("Meeting: " + meeting.getTitle());
            task.setSource("AI");
            task.setSourceMeeting(meeting);
            task.setSourceQuote(insight.getSourceQuote());
            String author = matchedSegment != null && matchedSegment.getSpeakerLabel() != null
                    ? matchedSegment.getSpeakerLabel() : currentUser.getFullName();
            task.setSourceAuthorName(author);
        }

        try {
            persistenceHelper.saveInsightWithTask(insight, task);
            log.info("Persisted Groq insight '{}' ({}) for meeting {}", title, insightType, meeting.getId());
        } catch (DataIntegrityViolationException e) {
            log.warn("Concurrent duplicate fingerprint for meeting {} — skipping", meeting.getId());
        }
    }

    private List<Map<String, Object>> callGroqForInsights(String prompt) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(groqApiKey);

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", "You are an expert conversation intelligence analyst. Extract accurate, structured insights from meeting transcript segments. Return valid JSON only. Keep reasoning concise and output compact valid JSON."),
                Map.of("role", "user", "content", prompt)
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", groqModel);
        body.put("messages", messages);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("temperature", 0.1);
        body.put("max_tokens", 3072);

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        ResponseEntity<String> response = restTemplate.postForEntity(GROQ_API_URL, request, String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new RestClientException("Groq returned HTTP " + response.getStatusCode());
        }

        try {
            JsonNode root = objectMapper.readTree(response.getBody());
            String content = root.path("choices").path(0).path("message").path("content").asText();
            String cleaned = content.strip();
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.replaceAll("^```[a-z]*\\r?\\n?", "").replaceAll("```$", "").strip();
            }

            JsonNode parsed = objectMapper.readTree(cleaned);
            JsonNode insightsNode = parsed.path("insights");
            if (insightsNode.isArray()) {
                return objectMapper.convertValue(insightsNode, new TypeReference<List<Map<String, Object>>>() {});
            }
            return List.of();
        } catch (Exception e) {
            log.error("Failed to parse Groq insights JSON: {}", e.getMessage());
            throw new RuntimeException("Failed to parse Groq insights response", e);
        }
    }

    private String buildInsightsPrompt(String meetingTitle, String formattedSegments) {
        int maxChars = 7000;
        String truncated = formattedSegments.length() > maxChars
                ? formattedSegments.substring(0, maxChars) + "\n[segments truncated]"
                : formattedSegments;

        return "Analyze the following meeting transcript segments and extract conversation intelligence insights.\n\n"
                + "Extract:\n"
                + "1. TASK: Explicit actionable work, commitments, or follow-ups to be done.\n"
                + "2. DECISION: Agreements or choices formally made or decided.\n"
                + "3. EVENT: Scheduled milestones, deadlines, or announcements.\n\n"
                + "Rules:\n"
                + "- Do NOT invent events, decisions, task owners, or dates not explicitly stated in the transcript.\n"
                + "- Quote the exact sentence from the transcript in 'source_quote'.\n"
                + "- Set 'segment_sequence' to the [Segment X] number where the statement was spoken.\n"
                + "- Set 'speaker_label' to the speaker name or label who spoke it.\n"
                + "- Return ONLY a valid JSON object matching this schema:\n"
                + "{\n"
                + "  \"insights\": [\n"
                + "    {\n"
                + "      \"type\": \"TASK\",\n"
                + "      \"title\": \"Concise title\",\n"
                + "      \"detail\": \"Supporting context\",\n"
                + "      \"source_quote\": \"Exact sentence quoted\",\n"
                + "      \"segment_sequence\": 1,\n"
                + "      \"speaker_label\": \"SPEAKER_00\",\n"
                + "      \"suggested_owner\": null,\n"
                + "      \"due_date\": null,\n"
                + "      \"confidence\": 0.85\n"
                + "    }\n"
                + "  ]\n"
                + "}\n\n"
                + "Meeting Title: " + meetingTitle + "\n\n"
                + "Transcript Segments:\n" + truncated;
    }

    private Integer parseInteger(Object val) {
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (Exception ignored) {}
        }
        return null;
    }

    private double parseDouble(Object val, double fallback) {
        if (val instanceof Number n) return n.doubleValue();
        if (val instanceof String s) {
            try { return Double.parseDouble(s.trim()); } catch (Exception ignored) {}
        }
        return fallback;
    }

    private LocalDate parseDate(Object val) {
        if (val == null) return null;
        String str = String.valueOf(val).trim();
        if (str.isBlank() || "null".equalsIgnoreCase(str)) return null;
        try {
            return LocalDate.parse(str);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private User resolveAssignee(Object ownerVal, Long workspaceId) {
        if (ownerVal == null) return null;
        String name = String.valueOf(ownerVal).trim();
        if (name.isBlank() || "null".equalsIgnoreCase(name)) return null;

        // Try exact match in workspace
        var memberships = workspaceMembershipRepository.findByWorkspaceIdWithUser(workspaceId);
        for (var wm : memberships) {
            User u = wm.getUser();
            if (u == null) continue;
            if (u.getFullName() != null && u.getFullName().equalsIgnoreCase(name)) return u;
            if (u.getDisplayName() != null && u.getDisplayName().equalsIgnoreCase(name)) return u;
        }
        // Try first name match
        for (var wm : memberships) {
            User u = wm.getUser();
            if (u == null) continue;
            if (u.getFullName() != null && u.getFullName().split(" ")[0].equalsIgnoreCase(name)) return u;
        }
        return null;
    }
}

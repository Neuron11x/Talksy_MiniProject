package com.talksy.service.intelligence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.MeetingSummaryDto;
import com.talksy.entity.*;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generates AI meeting summaries using the Groq API (OpenAI-compatible endpoint).
 *
 * <p>Uses the configurable Groq model (default: openai/gpt-oss-20b).
 * Falls back to deterministic extractive summary only when GROQ_API_KEY is not configured.
 * When Groq is configured and fails, an exception is thrown so existing data is preserved
 * and the user is alerted.
 */
@Service
public class GroqMeetingSummaryService {

    private static final Logger log = LoggerFactory.getLogger(GroqMeetingSummaryService.class);

    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";
    private static final String FALLBACK_MODEL = "deterministic-extractive";

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${groq.model:openai/gpt-oss-20b}")
    private String groqModel;

    private final TranscriptRepository transcriptRepository;
    private final TranscriptSegmentRepository transcriptSegmentRepository;
    private final TranscriptSpeakerMappingRepository transcriptSpeakerMappingRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingSummaryRepository meetingSummaryRepository;
    private final WorkspaceRepository workspaceRepository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    public GroqMeetingSummaryService(
            TranscriptRepository transcriptRepository,
            TranscriptSegmentRepository transcriptSegmentRepository,
            MeetingRepository meetingRepository,
            MeetingSummaryRepository meetingSummaryRepository,
            WorkspaceRepository workspaceRepository,
            ObjectMapper objectMapper) {
        this(transcriptRepository, transcriptSegmentRepository, null,
                meetingRepository, meetingSummaryRepository, workspaceRepository, objectMapper);
    }

    @Autowired
    public GroqMeetingSummaryService(
            TranscriptRepository transcriptRepository,
            TranscriptSegmentRepository transcriptSegmentRepository,
            @Autowired(required = false) TranscriptSpeakerMappingRepository transcriptSpeakerMappingRepository,
            MeetingRepository meetingRepository,
            MeetingSummaryRepository meetingSummaryRepository,
            WorkspaceRepository workspaceRepository,
            ObjectMapper objectMapper) {
        this.transcriptRepository = transcriptRepository;
        this.transcriptSegmentRepository = transcriptSegmentRepository;
        this.transcriptSpeakerMappingRepository = transcriptSpeakerMappingRepository;
        this.meetingRepository = meetingRepository;
        this.meetingSummaryRepository = meetingSummaryRepository;
        this.workspaceRepository = workspaceRepository;
        this.objectMapper = objectMapper;

        // Configure RestTemplate with connection and read timeouts
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000); // 10s
        factory.setReadTimeout(60_000);    // 60s
        this.restTemplate = new RestTemplate(factory);
    }

    @Transactional
    public MeetingSummaryDto generateAndPersist(Long workspaceId, Long meetingId) {
        Meeting meeting = meetingRepository.findById(meetingId)
                .filter(m -> m.getWorkspace().getId().equals(workspaceId))
                .orElseThrow(() -> new IllegalArgumentException("Meeting not found in workspace"));

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new IllegalArgumentException("Workspace not found"));

        // Build transcript text from stored segments (resolving speaker names when mapped)
        String transcriptText = buildTranscriptText(meetingId);

        MeetingSummary summary = meetingSummaryRepository.findByMeetingId(meetingId)
                .orElse(new MeetingSummary());
        summary.setMeeting(meeting);
        summary.setWorkspace(workspace);

        if (transcriptText.isBlank()) {
            // No transcript — use meeting metadata as context
            transcriptText = "Meeting: " + meeting.getTitle()
                    + "\nDescription: " + (meeting.getDescription() != null ? meeting.getDescription() : "No description provided.");
        }

        boolean groqAvailable = groqApiKey != null && !groqApiKey.isBlank();

        if (groqAvailable) {
            try {
                Map<String, Object> result = callGroq(meeting.getTitle(), transcriptText);
                summary.setOverallSummary((String) result.get("overall_summary"));
                summary.setKeyPointsJson(toJson(result.get("key_points")));
                summary.setDecisionsJson(toJson(result.get("decisions")));
                summary.setConclusionsJson(toJson(result.get("conclusions")));
                summary.setAiModel(groqModel);
                log.info("Groq summary successfully generated for meeting {} with model {}", meetingId, groqModel);
            } catch (Exception e) {
                log.error("Groq API call failed for meeting {}: {}", meetingId, e.getMessage());
                // Propagate exception so caller receives meaningful error and existing saved data is preserved
                throw new RuntimeException("Groq AI summary generation failed: " + e.getMessage(), e);
            }
        } else {
            log.info("GROQ_API_KEY not set — using deterministic fallback for meeting {}", meetingId);
            applyDeterministicFallback(summary, meeting, transcriptText);
        }

        MeetingSummary saved = meetingSummaryRepository.save(summary);
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public Optional<MeetingSummaryDto> getExisting(Long workspaceId, Long meetingId) {
        return meetingSummaryRepository.findByMeetingId(meetingId)
                .filter(s -> s.getWorkspace().getId().equals(workspaceId))
                .map(this::toDto);
    }

    public boolean isGroqAvailable() {
        return groqApiKey != null && !groqApiKey.isBlank();
    }

    public String getGroqModel() {
        return groqModel;
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private String buildTranscriptText(Long meetingId) {
        List<Transcript> transcripts = transcriptRepository.findByMeetingIdOrderByCreatedAtDesc(meetingId);
        if (transcripts.isEmpty()) return "";

        Transcript transcript = transcripts.get(0);
        List<TranscriptSegment> segments = transcriptSegmentRepository
                .findByTranscriptIdOrderBySequenceOrderAsc(transcript.getId());

        // Resolve speaker display names if mappings exist
        Map<String, String> speakerDisplayNames = new HashMap<>();
        if (transcriptSpeakerMappingRepository != null) {
            var mappings = transcriptSpeakerMappingRepository.findByTranscriptId(transcript.getId());
            for (var m : mappings) {
                speakerDisplayNames.put(m.getSpeakerLabel(), m.resolveDisplayName());
            }
        }

        return segments.stream()
                .map(s -> {
                    String speaker = s.getSpeakerLabel();
                    if (speaker != null && speakerDisplayNames.containsKey(speaker)) {
                        speaker = speakerDisplayNames.get(speaker);
                    } else if (speaker == null || speaker.isBlank()) {
                        speaker = "Speaker";
                    }
                    return speaker + ": " + s.getContent();
                })
                .collect(Collectors.joining("\n"));
    }

    private Map<String, Object> callGroq(String meetingTitle, String transcriptText) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(groqApiKey);

        String prompt = buildPrompt(meetingTitle, transcriptText);

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", "You are an expert executive meeting summarization assistant. Analyze the transcript and output valid JSON only. Keep reasoning concise and output compact valid JSON."),
                Map.of("role", "user", "content", prompt)
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", groqModel);
        body.put("messages", messages);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("temperature", 0.2);
        body.put("max_tokens", 3072);

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        ResponseEntity<String> response = restTemplate.postForEntity(GROQ_API_URL, request, String.class);

        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new RestClientException("Groq returned HTTP " + response.getStatusCode());
        }

        JsonNode root = parseJson(response.getBody());
        String content = root.path("choices").path(0).path("message").path("content").asText();

        return extractStructuredJson(content);
    }

    private String buildPrompt(String meetingTitle, String transcriptText) {
        int maxChars = 6000;
        String truncated = transcriptText.length() > maxChars
                ? transcriptText.substring(0, maxChars) + "\n[transcript truncated]"
                : transcriptText;

        return "Analyze the following meeting transcript and return a JSON object with exactly these fields:\n"
                + "{\n"
                + "  \"overall_summary\": \"2-4 sentence executive overview of the meeting\",\n"
                + "  \"key_points\": [\"discussion point 1\", \"discussion point 2\"],\n"
                + "  \"decisions\": [\"important decision 1\", \"important decision 2\"],\n"
                + "  \"conclusions\": [\"conclusion or follow-up requirement 1\", \"follow-up requirement 2\"]\n"
                + "}\n\n"
                + "Rules:\n"
                + "- All array fields (key_points, decisions, conclusions) must be JSON arrays of strings. If none, return [].\n"
                + "- In conclusions, include both final outcomes and explicit follow-up requirements.\n"
                + "- Use only facts directly supported by the transcript.\n"
                + "- Do not invent events, decisions, or participants.\n"
                + "- Return ONLY the JSON object, no markdown code block, no explanation.\n\n"
                + "Meeting Title: " + meetingTitle + "\n\n"
                + "Transcript:\n" + truncated;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractStructuredJson(String content) {
        try {
            String cleaned = content.strip();
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.replaceAll("^```[a-z]*\\r?\\n?", "").replaceAll("```$", "").strip();
            }
            Map<String, Object> parsed = objectMapper.readValue(cleaned, new TypeReference<Map<String, Object>>() {});
            normalizeListField(parsed, "key_points");
            normalizeListField(parsed, "decisions");
            normalizeListField(parsed, "conclusions");
            return parsed;
        } catch (Exception e) {
            log.warn("Could not parse Groq JSON response, using raw content: {}", e.getMessage());
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("overall_summary", content.length() > 500 ? content.substring(0, 500) : content);
            fallback.put("key_points", List.of());
            fallback.put("decisions", List.of());
            fallback.put("conclusions", List.of());
            return fallback;
        }
    }

    private void normalizeListField(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val instanceof String s) {
            map.put(key, List.of(s));
        } else if (val == null) {
            map.put(key, List.of());
        }
    }

    private void applyDeterministicFallback(MeetingSummary summary, Meeting meeting, String transcriptText) {
        summary.setOverallSummary("Meeting: " + meeting.getTitle()
                + ". Transcript was processed locally. "
                + "Generate a summary by uploading the meeting recording.");
        summary.setKeyPointsJson(toJson(List.of("See transcript segments for details")));
        summary.setDecisionsJson(toJson(List.of()));
        summary.setConclusionsJson(toJson(List.of()));
        summary.setAiModel(FALLBACK_MODEL);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Groq response JSON", e);
        }
    }

    private MeetingSummaryDto toDto(MeetingSummary s) {
        MeetingSummaryDto dto = new MeetingSummaryDto();
        dto.setId(s.getId());
        dto.setMeetingId(s.getMeeting().getId());
        dto.setWorkspaceId(s.getWorkspace().getId());
        dto.setOverallSummary(s.getOverallSummary());
        dto.setAiModel(s.getAiModel());
        dto.setCreatedAt(s.getCreatedAt());
        dto.setUpdatedAt(s.getUpdatedAt());

        dto.setKeyPoints(parseStringList(s.getKeyPointsJson()));
        dto.setDecisions(parseStringList(s.getDecisionsJson()));
        dto.setConclusions(parseStringList(s.getConclusionsJson()));

        return dto;
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}

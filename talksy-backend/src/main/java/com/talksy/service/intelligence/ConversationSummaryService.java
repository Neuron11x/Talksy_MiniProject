package com.talksy.service.intelligence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ConversationSummaryDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Generates structured AI summaries of Channel, Group, and Direct Message conversations
 * using Talksy's configured Groq provider and model.
 *
 * <p>Does NOT auto-create Tasks, Meetings, or Reminders, and never fabricates a summary
 * when the AI provider is unavailable or returns malformed output.
 */
@Service
public class ConversationSummaryService {

    private static final Logger log = LoggerFactory.getLogger(ConversationSummaryService.class);
    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(DEFAULT_ZONE);

    static final int PAGE_SIZE = 100;
    static final int MAX_TOTAL_MESSAGES = 300;
    static final int CHUNK_MESSAGE_LIMIT = 60;
    static final int CHUNK_CHAR_LIMIT = 12000;

    @Value("${groq.api.key:}")
    private String groqApiKey;

    @Value("${groq.model:openai/gpt-oss-20b}")
    private String groqModel;

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final ChannelMessageRepository channelMessageRepository;
    private final DirectConversationRepository dmConversationRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final DirectMessageRepository dmMessageRepository;
    private final ObjectMapper objectMapper;
    private RestTemplate restTemplate;

    public ConversationSummaryService(
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            ChannelRepository channelRepository,
            ChannelMembershipRepository channelMembershipRepository,
            ChannelMessageRepository channelMessageRepository,
            DirectConversationRepository dmConversationRepository,
            DirectConversationMembershipRepository dmMembershipRepository,
            DirectMessageRepository dmMessageRepository,
            ObjectMapper objectMapper) {
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.channelMessageRepository = channelMessageRepository;
        this.dmConversationRepository = dmConversationRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.dmMessageRepository = dmMessageRepository;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(45_000);
        this.restTemplate = new RestTemplate(factory);
    }

    /** Package-private for testing provider failure/mocking cleanly. */
    void setRestTemplate(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    /** Package-private for testing. */
    void setGroqConfig(String apiKey, String model) {
        this.groqApiKey = apiKey;
        this.groqModel = model;
    }

    @Transactional(readOnly = true)
    public ConversationSummaryDto summarizeChannel(Long workspaceId, Long channelId, User currentUser) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: not a member of workspace " + workspaceId);
        }
        Channel channel = channelRepository.findById(channelId)
                .orElseThrow(() -> new ResourceNotFoundException("Channel", "id", channelId));
        if (!channel.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Channel", "id", channelId);
        }
        if (Boolean.TRUE.equals(channel.getIsPrivate())
                && !channelMembershipRepository.existsByChannelIdAndUserId(channelId, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: not a member of private channel " + channelId);
        }

        // Paginate newest-first up to MAX_TOTAL_MESSAGES, deduplicate, then reverse to chronological order
        List<MessageRecord> collectedDesc = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        long totalCount = 0;
        int pageNum = 0;
        boolean hasMore = true;

        while (hasMore && collectedDesc.size() < MAX_TOTAL_MESSAGES) {
            Page<ChannelMessage> page = channelMessageRepository.findPageByChannelId(
                    channelId, PageRequest.of(pageNum, PAGE_SIZE));
            if (pageNum == 0) {
                totalCount = page.getTotalElements();
            }
            for (ChannelMessage m : page.getContent()) {
                if (m.getId() != null && seenIds.add(m.getId())) {
                    collectedDesc.add(new MessageRecord(
                            m.getId(),
                            displayNameOf(m.getSender()),
                            m.getContent(),
                            m.getAttachmentName(),
                            m.getCreatedAt()));
                    if (collectedDesc.size() >= MAX_TOTAL_MESSAGES) break;
                }
            }
            hasMore = page.hasNext();
            pageNum++;
        }

        Collections.reverse(collectedDesc);
        return buildAndGenerate(
                "CHANNEL", workspaceId, channelId, "#" + channel.getName(),
                collectedDesc, totalCount);
    }

    @Transactional(readOnly = true)
    public ConversationSummaryDto summarizeDirectConversation(Long conversationId, User currentUser) {
        DirectConversation conv = dmConversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", conversationId));
        if (!dmMembershipRepository.existsByConversationIdAndUserId(conversationId, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: not a member of DM conversation " + conversationId);
        }

        List<MessageRecord> collectedDesc = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        long totalCount = 0;
        int pageNum = 0;
        boolean hasMore = true;

        while (hasMore && collectedDesc.size() < MAX_TOTAL_MESSAGES) {
            Page<DirectMessage> page = dmMessageRepository.findPageByConversationId(
                    conversationId, PageRequest.of(pageNum, PAGE_SIZE));
            if (pageNum == 0) {
                totalCount = page.getTotalElements();
            }
            for (DirectMessage m : page.getContent()) {
                if (m.getId() != null && seenIds.add(m.getId())) {
                    collectedDesc.add(new MessageRecord(
                            m.getId(),
                            displayNameOf(m.getSender()),
                            m.getContent(),
                            m.getAttachmentName(),
                            m.getCreatedAt()));
                    if (collectedDesc.size() >= MAX_TOTAL_MESSAGES) break;
                }
            }
            hasMore = page.hasNext();
            pageNum++;
        }

        Collections.reverse(collectedDesc);
        Long wsId = conv.getWorkspace() != null ? conv.getWorkspace().getId() : null;
        return buildAndGenerate(
                "DIRECT_MESSAGE", wsId, conversationId, "Direct Message",
                collectedDesc, totalCount);
    }

    // =========================================================================
    // Core hierarchical summarization pipeline
    // =========================================================================

    private ConversationSummaryDto buildAndGenerate(
            String type,
            Long workspaceId,
            Long conversationId,
            String name,
            List<MessageRecord> chronologicalMessages,
            long totalMessageCount) {

        ConversationSummaryDto dto = new ConversationSummaryDto();
        dto.setConversationType(type);
        dto.setWorkspaceId(workspaceId);
        dto.setConversationId(conversationId);
        dto.setConversationName(name);
        dto.setTotalMessageCount(totalMessageCount);
        dto.setSummarizedMessageCount(chronologicalMessages.size());
        dto.setGeneratedAt(Instant.now());
        dto.setAiProvider("groq");
        dto.setAiModel(groqModel);

        if (chronologicalMessages.isEmpty()) {
            dto.setEmpty(true);
            dto.setPartialHistory(false);
            dto.setChunked(false);
            dto.setRangeDescription("No messages in this conversation yet.");
            dto.setDiscussionOverview("There are no messages to summarize in this conversation yet.");
            return dto;
        }

        dto.setEmpty(false);
        dto.setFromTimestamp(chronologicalMessages.get(0).createdAt());
        dto.setToTimestamp(chronologicalMessages.get(chronologicalMessages.size() - 1).createdAt());
        boolean partial = totalMessageCount > chronologicalMessages.size();
        dto.setPartialHistory(partial);
        dto.setRangeDescription(partial
                ? "Most recent " + chronologicalMessages.size() + " of " + totalMessageCount + " messages"
                : "All " + chronologicalMessages.size() + " messages");

        if (groqApiKey == null || groqApiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI summarization is not configured (missing Groq API key).");
        }

        List<List<MessageRecord>> chunks = partitionChunks(chronologicalMessages);
        dto.setChunked(chunks.size() > 1);

        JsonNode finalJson;
        if (chunks.size() == 1) {
            String formatted = formatMessages(chunks.get(0));
            finalJson = callGroqStructuredSummary(name, formatted, false);
        } else {
            List<String> chunkSummaries = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                String chunkText = formatMessages(chunks.get(i));
                JsonNode chunkNode = callGroqStructuredSummary(
                        name + " (Part " + (i + 1) + " of " + chunks.size() + ")",
                        chunkText,
                        true);
                chunkSummaries.add("Part " + (i + 1) + ": " + chunkNode.toString());
            }
            finalJson = callGroqStructuredSummary(name, String.join("\n\n", chunkSummaries), false);
        }

        populateDtoFromJson(dto, finalJson);
        return dto;
    }

    private List<List<MessageRecord>> partitionChunks(List<MessageRecord> messages) {
        List<List<MessageRecord>> chunks = new ArrayList<>();
        List<MessageRecord> current = new ArrayList<>();
        int currentChars = 0;

        for (MessageRecord m : messages) {
            String line = formatSingleMessage(m);
            if (!current.isEmpty() && (current.size() >= CHUNK_MESSAGE_LIMIT || currentChars + line.length() > CHUNK_CHAR_LIMIT)) {
                chunks.add(current);
                current = new ArrayList<>();
                currentChars = 0;
            }
            current.add(m);
            currentChars += line.length();
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    private JsonNode callGroqStructuredSummary(String conversationName, String transcriptText, boolean isChunk) {
        String systemPrompt = """
                You are Talksy's conversation summarization engine.
                Summarize the provided chat conversation accurately and concisely.
                Return ONLY valid JSON with this exact schema:
                {
                  "discussionOverview": "1-3 sentence overview of what the conversation is about",
                  "keyPoints": ["concise key topic or point discussed"],
                  "decisions": ["only decisions explicitly confirmed by participants"],
                  "actionItems": [
                    {
                      "description": "task or responsibility discussed",
                      "assignee": "person name or null if unassigned",
                      "status": "CONFIRMED" | "PROPOSED"
                    }
                  ],
                  "deadlines": ["explicitly mentioned dates/deadlines with context"],
                  "pendingDiscussions": ["unresolved questions or open topics"]
                }
                Strict rules:
                - NEVER invent decisions, assignees, participants, or deadlines not stated in the messages.
                - Clearly distinguish CONFIRMED commitments (agreed/accepted by the person) from PROPOSED action items (requested or suggested without confirmation).
                - Use empty arrays [] when a section has no genuine items.
                """ + (isChunk ? "\nThis is one chronological segment of a longer conversation; preserve all confirmed decisions, action items, deadlines, and open questions." : "");

        String userPrompt = "Conversation: " + conversationName + "\n\nMessages:\n" + transcriptText;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", groqModel);
        body.put("temperature", 0.15);
        body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(groqApiKey);

        ResponseEntity<String> response;
        try {
            response = restTemplate.exchange(
                    GROQ_API_URL, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode().value() == 429) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "AI summary rate limit reached. Please retry in a moment.");
            }
            log.warn("Groq summary request failed with status {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI summary provider returned an error (" + ex.getStatusCode().value() + "). Please retry.");
        } catch (ResourceAccessException ex) {
            log.warn("Groq summary request timed out or unreachable: {}", ex.getMessage());
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "AI summary request timed out. Please retry.");
        } catch (Exception ex) {
            log.warn("Groq summary request failed: {}", ex.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Unable to reach AI summary provider. Please retry.");
        }

        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null || response.getBody().isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI summary provider returned an empty response. Please retry.");
        }

        try {
            JsonNode root = objectMapper.readTree(response.getBody());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "AI summary response was empty. Please retry.");
            }
            return objectMapper.readTree(content);
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception ex) {
            log.warn("Failed to parse Groq summary JSON: {}", ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "AI summary response could not be parsed. Please retry.");
        }
    }

    private void populateDtoFromJson(ConversationSummaryDto dto, JsonNode json) {
        String overview = json.path("discussionOverview").asText("").trim();
        if (overview.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "AI summary omitted discussion overview. Please retry.");
        }
        dto.setDiscussionOverview(overview);
        dto.setKeyPoints(readStringArray(json.path("keyPoints")));
        dto.setDecisions(readStringArray(json.path("decisions")));
        dto.setDeadlines(readStringArray(json.path("deadlines")));
        dto.setPendingDiscussions(readStringArray(json.path("pendingDiscussions")));

        List<ConversationSummaryDto.ActionItemDto> items = new ArrayList<>();
        JsonNode actionNode = json.path("actionItems");
        if (actionNode.isArray()) {
            for (JsonNode n : actionNode) {
                String desc = n.path("description").asText("").trim();
                if (desc.isBlank()) continue;
                String assignee = n.hasNonNull("assignee") ? n.path("assignee").asText("").trim() : null;
                if (assignee != null && (assignee.isBlank() || "null".equalsIgnoreCase(assignee))) {
                    assignee = null;
                }
                String status = n.path("status").asText("PROPOSED").trim().toUpperCase(Locale.ROOT);
                if (!"CONFIRMED".equals(status) && !"PROPOSED".equals(status)) {
                    status = "PROPOSED";
                }
                items.add(new ConversationSummaryDto.ActionItemDto(desc, assignee, status));
            }
        }
        dto.setActionItems(items);
    }

    private List<String> readStringArray(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String val = item.asText("").trim();
                if (!val.isBlank()) list.add(val);
            }
        }
        return list;
    }

    private String formatMessages(List<MessageRecord> records) {
        StringBuilder sb = new StringBuilder();
        for (MessageRecord r : records) {
            sb.append(formatSingleMessage(r)).append("\n");
        }
        return sb.toString();
    }

    private String formatSingleMessage(MessageRecord r) {
        String ts = r.createdAt() != null ? TS_FMT.format(r.createdAt()) : "";
        String body = (r.content() != null && !r.content().isBlank())
                ? r.content().trim()
                : (r.attachmentName() != null ? "[Attachment: " + r.attachmentName() + "]" : "");
        return "[" + ts + "] " + r.senderName() + ": " + body;
    }

    private String displayNameOf(User u) {
        if (u == null) return "Member";
        if (u.getDisplayName() != null && !u.getDisplayName().isBlank()) return u.getDisplayName().trim();
        if (u.getFullName() != null && !u.getFullName().isBlank()) return u.getFullName().trim();
        return u.getEmail();
    }

    private record MessageRecord(Long id, String senderName, String content, String attachmentName, Instant createdAt) {}
}

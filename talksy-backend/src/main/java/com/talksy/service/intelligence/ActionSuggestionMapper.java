package com.talksy.service.intelligence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ActionSuggestionDto;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.ActionSuggestion;
import com.talksy.entity.DirectConversationMembership;
import com.talksy.entity.User;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.UserRepository;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ActionSuggestionMapper {

    private static final Logger log = LoggerFactory.getLogger(ActionSuggestionMapper.class);

    private final ObjectMapper objectMapper;
    private final UserRepository userRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public ActionSuggestionMapper(ObjectMapper objectMapper,
                                  UserRepository userRepository,
                                  DirectConversationMembershipRepository dmMembershipRepository,
                                  SimpMessagingTemplate messagingTemplate) {
        this.objectMapper = objectMapper;
        this.userRepository = userRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.messagingTemplate = messagingTemplate;
    }

    public ActionSuggestionDto toDto(ActionSuggestion s) {
        ActionSuggestionDto dto = new ActionSuggestionDto();
        dto.setId(s.getId());
        dto.setWorkspaceId(s.getWorkspace() != null ? s.getWorkspace().getId() : null);
        dto.setSourceType(s.getSourceType() != null ? s.getSourceType().name() : null);
        dto.setChannelId(s.getChannel() != null ? s.getChannel().getId() : null);
        dto.setDirectConversationId(s.getDirectConversation() != null ? s.getDirectConversation().getId() : null);
        dto.setPrimaryChannelMessageId(s.getPrimaryChannelMessage() != null ? s.getPrimaryChannelMessage().getId() : null);
        dto.setPrimaryDmMessageId(s.getPrimaryDmMessage() != null ? s.getPrimaryDmMessage().getId() : null);
        dto.setSourceMessageIds(parseLongList(s.getSourceMessageIdsJson()));
        dto.setSourceExcerpt(s.getSourceExcerpt());
        if (s.getSourceAuthor() != null) {
            dto.setSourceAuthor(toUserSummary(s.getSourceAuthor()));
        }
        dto.setActionType(s.getActionType() != null ? s.getActionType().name() : null);
        dto.setLifecycleStatus(s.getLifecycleStatus() != null ? s.getLifecycleStatus().name() : null);
        dto.setTitle(s.getTitle());
        dto.setDescription(s.getDescription());
        dto.setPriority(s.getPriority());
        if (s.getSuggestedAssignee() != null) {
            dto.setSuggestedAssignee(toUserSummary(s.getSuggestedAssignee()));
        }
        dto.setSuggestedAssigneeName(s.getSuggestedAssigneeName());
        dto.setDueDate(s.getDueDate());
        dto.setDueTime(s.getDueTime());
        dto.setProposedStartTime(s.getProposedStartTime());
        dto.setProposedEndTime(s.getProposedEndTime());
        dto.setTimezone(s.getTimezone());

        List<Long> participantIds = new ArrayList<>(new LinkedHashSet<>(parseLongList(s.getParticipantIdsJson())));
        dto.setParticipantIds(participantIds);
        if (!participantIds.isEmpty()) {
            Map<Long, User> byId = userRepository.findAllById(participantIds).stream()
                    .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
            List<UserSummaryDto> summaries = new ArrayList<>();
            Set<Long> seenUserIds = new LinkedHashSet<>();
            for (Long pid : participantIds) {
                User u = byId.get(pid);
                if (u != null && seenUserIds.add(u.getId())) {
                    summaries.add(toUserSummary(u));
                }
            }
            dto.setParticipants(summaries);
        }

        dto.setMissingFields(parseStringList(s.getMissingFieldsJson()));
        dto.setClarificationPrompt(s.getClarificationPrompt());
        dto.setConfidenceScore(s.getConfidenceScore());
        dto.setConfidenceLabel(s.getConfidenceLabel() != null ? s.getConfidenceLabel().name() : null);
        dto.setReasoning(s.getReasoning());
        dto.setSourceInsightId(s.getSourceInsight() != null ? s.getSourceInsight().getId() : null);
        dto.setCreatedTaskId(s.getCreatedTask() != null ? s.getCreatedTask().getId() : null);
        dto.setCreatedMeetingId(s.getCreatedMeeting() != null ? s.getCreatedMeeting().getId() : null);
        if (s.getReviewedBy() != null) {
            dto.setReviewedBy(toUserSummary(s.getReviewedBy()));
        }
        dto.setReviewedAt(s.getReviewedAt());
        dto.setVersion(s.getVersion());
        dto.setCreatedAt(s.getCreatedAt());
        dto.setUpdatedAt(s.getUpdatedAt());
        return dto;
    }

    public UserSummaryDto toUserSummary(User u) {
        if (u == null) return null;
        User target = u;
        if (!Hibernate.isInitialized(target)) {
            target = userRepository.findById(target.getId()).orElse(null);
            if (target == null) return null;
        }
        return new UserSummaryDto(
                target.getId(),
                target.getEmail(),
                target.getFullName(),
                target.getDisplayName(),
                target.getInitials(),
                target.getAvatarColor()
        );
    }

    public String writeLongList(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return "[]";
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (Exception e) {
            return "[]";
        }
    }

    public String writeStringList(List<String> values) {
        if (values == null || values.isEmpty()) return "[]";
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception e) {
            return "[]";
        }
    }

    public List<Long> parseLongList(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<Long> list = objectMapper.readValue(json, new TypeReference<>() {});
            return list != null ? new ArrayList<>(list) : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<>() {});
            return list != null ? new ArrayList<>(list) : new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public void broadcastSuggestionEvent(ActionSuggestion suggestion, String eventType) {
        try {
            ActionSuggestionDto dto = toDto(suggestion);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventType", eventType);
            payload.put("suggestion", dto);

            if (suggestion.getSourceType() == ActionSuggestion.SourceType.CHANNEL_MESSAGE
                    && suggestion.getChannel() != null
                    && suggestion.getWorkspace() != null) {
                String dest = "/topic/workspaces/" + suggestion.getWorkspace().getId()
                        + "/channels/" + suggestion.getChannel().getId() + "/action-suggestions";
                messagingTemplate.convertAndSend(dest, payload);
            } else if (suggestion.getSourceType() == ActionSuggestion.SourceType.DIRECT_MESSAGE
                    && suggestion.getDirectConversation() != null) {
                Long convId = suggestion.getDirectConversation().getId();
                String userDest = "/queue/dm/" + convId + "/action-suggestions";
                List<DirectConversationMembership> members = dmMembershipRepository.findByConversationIdWithUser(convId);
                for (DirectConversationMembership m : members) {
                    messagingTemplate.convertAndSendToUser(m.getUser().getEmail(), userDest, payload);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to broadcast action suggestion {} event {}: {}",
                    suggestion.getId(), eventType, e.getMessage());
        }
    }
}


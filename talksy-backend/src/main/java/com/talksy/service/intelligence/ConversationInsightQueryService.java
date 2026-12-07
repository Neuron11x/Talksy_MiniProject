package com.talksy.service.intelligence;

import com.talksy.dto.ConversationInsightDto;
import com.talksy.dto.UpdateInsightStatusRequest;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Read-side and management service for ConversationInsights.
 *
 * <p>All methods enforce authorization:
 * <ul>
 *   <li>Channel insights require workspace membership and, for private channels, channel membership.</li>
 *   <li>DM insights require conversation membership.</li>
 *   <li>Workspace-scoped queries require workspace membership.</li>
 * </ul>
 */
@Service
public class ConversationInsightQueryService {

    private final ConversationInsightRepository insightRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final DirectConversationRepository conversationRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final TaskRepository taskRepository;
    private final ExtractiveConversationSummarizer summarizer;
    private final TranscriptSpeakerMappingRepository mappingRepository;

    public ConversationInsightQueryService(
            ConversationInsightRepository insightRepository,
            ChannelRepository channelRepository,
            ChannelMembershipRepository channelMembershipRepository,
            DirectConversationRepository conversationRepository,
            DirectConversationMembershipRepository dmMembershipRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            TaskRepository taskRepository,
            ExtractiveConversationSummarizer summarizer) {
        this(insightRepository, channelRepository, channelMembershipRepository,
                conversationRepository, dmMembershipRepository, workspaceRepository,
                workspaceMembershipRepository, taskRepository, summarizer, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ConversationInsightQueryService(
            ConversationInsightRepository insightRepository,
            ChannelRepository channelRepository,
            ChannelMembershipRepository channelMembershipRepository,
            DirectConversationRepository conversationRepository,
            DirectConversationMembershipRepository dmMembershipRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            TaskRepository taskRepository,
            ExtractiveConversationSummarizer summarizer,
            TranscriptSpeakerMappingRepository mappingRepository) {
        this.insightRepository = insightRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.conversationRepository = conversationRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.taskRepository = taskRepository;
        this.summarizer = summarizer;
        this.mappingRepository = mappingRepository;
    }

    // =========================================================================
    // Channel insights
    // =========================================================================

    @Transactional(readOnly = true)
    public List<ConversationInsightDto> getChannelInsights(Long workspaceId, Long channelId, User currentUser) {
        verifyWorkspaceMembership(workspaceId, currentUser);
        Channel channel = verifyChannelAccess(workspaceId, channelId, currentUser);
        return insightRepository.findByChannelId(workspaceId, channelId)
                .stream().map(this::toDto).toList();
    }

    /**
     * Generates a fresh extractive summary for a channel by running the
     * {@link ExtractiveConversationSummarizer} against recent persisted messages.
     *
     * <p>Each call invalidates old summaries and persists new SUMMARY insights
     * linked to their source messages. This is NOT generative AI — sentences
     * are verbatim excerpts from real messages, scored by importance signals.
     */
    @Transactional
    public List<ConversationInsightDto> getChannelSummary(Long workspaceId, Long channelId, User currentUser) {
        verifyWorkspaceMembership(workspaceId, currentUser);
        verifyChannelAccess(workspaceId, channelId, currentUser);

        List<ConversationInsight> freshSummaries = summarizer.summarizeChannel(workspaceId, channelId);
        if (!freshSummaries.isEmpty()) {
            return freshSummaries.stream().map(this::toDto).toList();
        }

        // No scorable messages found — fall back to high-confidence non-summary insights
        return insightRepository.findByChannelId(workspaceId, channelId).stream()
                .filter(ci -> ci.getConfidenceLabel() == ConversationInsight.ConfidenceLabel.HIGH
                        && ci.getInsightType() != ConversationInsight.InsightType.SUMMARY)
                .limit(8)
                .map(this::toDto)
                .toList();
    }

    // =========================================================================
    // DM insights
    // =========================================================================

    @Transactional(readOnly = true)
    public List<ConversationInsightDto> getDmInsights(Long conversationId, User currentUser) {
        verifyDmMembership(conversationId, currentUser);
        return insightRepository.findByConversationId(conversationId)
                .stream().map(this::toDto).toList();
    }

    /**
     * Generates a fresh extractive summary for a direct conversation.
     * Invalidates old summaries, then scores and persists new SUMMARY insights.
     */
    @Transactional
    public List<ConversationInsightDto> getDmSummary(Long conversationId, User currentUser) {
        verifyDmMembership(conversationId, currentUser);

        List<ConversationInsight> freshSummaries = summarizer.summarizeConversation(conversationId);
        if (!freshSummaries.isEmpty()) {
            return freshSummaries.stream().map(this::toDto).toList();
        }

        // Fallback: top high-confidence non-summary insights
        return insightRepository.findByConversationId(conversationId).stream()
                .filter(ci -> ci.getConfidenceLabel() == ConversationInsight.ConfidenceLabel.HIGH
                        && ci.getInsightType() != ConversationInsight.InsightType.SUMMARY)
                .limit(8)
                .map(this::toDto)
                .toList();
    }

    // =========================================================================
    // Review management
    // =========================================================================

    @Transactional
    public ConversationInsightDto updateStatus(Long insightId, UpdateInsightStatusRequest request, User currentUser) {
        ConversationInsight insight = insightRepository.findById(insightId)
                .orElseThrow(() -> new ResourceNotFoundException("ConversationInsight", "id", insightId));

        // Authorization: user must be a workspace member
        verifyWorkspaceMembership(insight.getWorkspace().getId(), currentUser);

        String newStatus = request.getReviewStatus();
        if (newStatus == null || (!newStatus.equals("ACCEPTED") && !newStatus.equals("DISMISSED"))) {
            throw new IllegalArgumentException("reviewStatus must be ACCEPTED or DISMISSED");
        }

        // If ACCEPTED and no linked task yet, optionally link to an existing one
        if ("ACCEPTED".equals(newStatus) && insight.getLinkedTask() == null) {
            if (request.getExistingTaskId() != null) {
                Task existingTask = taskRepository.findById(request.getExistingTaskId())
                        .orElseThrow(() -> new ResourceNotFoundException("Task", "id", request.getExistingTaskId()));
                if (!existingTask.getWorkspace().getId().equals(insight.getWorkspace().getId())) {
                    throw new AccessDeniedException("Task does not belong to this workspace");
                }
                insight.setLinkedTask(existingTask);
            }
            // If no existingTaskId supplied, the insight remains without a task
            // (UI will handle creating a task from the insight in phase 5B)
        }

        insight.setReviewStatus(ConversationInsight.ReviewStatus.valueOf(newStatus));
        return toDto(insightRepository.save(insight));
    }

    // =========================================================================
    // DTO mapping
    // =========================================================================

    public ConversationInsightDto toDto(ConversationInsight ci) {
        ConversationInsightDto dto = new ConversationInsightDto();
        dto.setId(ci.getId());
        dto.setWorkspaceId(ci.getWorkspace() != null ? ci.getWorkspace().getId() : null);
        dto.setInsightType(ci.getInsightType() != null ? ci.getInsightType().name() : null);
        dto.setTitle(ci.getTitle());
        dto.setDetail(ci.getDetail());
        dto.setSourceQuote(ci.getSourceQuote());

        if (ci.getAssignee() != null) {
            User u = ci.getAssignee();
            dto.setAssignee(new UserSummaryDto(u.getId(), u.getEmail(), u.getFullName(),
                    u.getDisplayName(), u.getInitials(), u.getAvatarColor()));
        }

        dto.setEventDate(ci.getEventDate());
        dto.setEventTime(ci.getEventTime());
        dto.setConfidenceScore(ci.getConfidenceScore());
        dto.setConfidenceLabel(ci.getConfidenceLabel() != null ? ci.getConfidenceLabel().name() : null);
        dto.setSourceType(ci.getSourceType() != null ? ci.getSourceType().name() : null);

        if (ci.getSourceChannelMessage() != null) {
            dto.setSourceChannelMessageId(ci.getSourceChannelMessage().getId());
        }
        if (ci.getSourceDmMessage() != null) {
            dto.setSourceDmMessageId(ci.getSourceDmMessage().getId());
        }
        if (ci.getSourceMeeting() != null) {
            dto.setSourceMeetingId(ci.getSourceMeeting().getId());
        }
        if (ci.getSourceTranscriptSegment() != null) {
            TranscriptSegment seg = ci.getSourceTranscriptSegment();
            dto.setSourceTranscriptSegmentId(seg.getId());
            if (seg.getSpeakerLabel() != null && !seg.getSpeakerLabel().isBlank()) {
                dto.setSpeakerLabel(seg.getSpeakerLabel());
                String resolvedName = seg.getSpeakerLabel();
                if (seg.getTranscript() != null && mappingRepository != null) {
                    var mapping = mappingRepository.findByTranscriptIdAndSpeakerLabel(seg.getTranscript().getId(), seg.getSpeakerLabel());
                    if (mapping.isPresent()) {
                        resolvedName = mapping.get().resolveDisplayName();
                    }
                }
                dto.setSpeakerDisplayName(resolvedName);
            }
        }

        dto.setReviewStatus(ci.getReviewStatus() != null ? ci.getReviewStatus().name() : null);
        dto.setLinkedTaskId(ci.getLinkedTask() != null ? ci.getLinkedTask().getId() : null);
        dto.setLinkedReminderId(ci.getLinkedReminder() != null ? ci.getLinkedReminder().getId() : null);
        dto.setSummarySourceCount(ci.getSummarySourceCount());
        dto.setCreatedAt(ci.getCreatedAt());
        return dto;
    }

    // =========================================================================
    // Authorization helpers
    // =========================================================================

    private void verifyWorkspaceMembership(Long workspaceId, User user) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, user.getId())) {
            throw new AccessDeniedException("You are not a member of workspace " + workspaceId);
        }
    }

    private Channel verifyChannelAccess(Long workspaceId, Long channelId, User user) {
        Channel channel = channelRepository.findById(channelId)
                .orElseThrow(() -> new ResourceNotFoundException("Channel", "id", channelId));
        if (!channel.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Channel", "id", channelId);
        }
        if (Boolean.TRUE.equals(channel.getIsPrivate())
                && !channelMembershipRepository.existsByChannelIdAndUserId(channelId, user.getId())) {
            throw new AccessDeniedException("You do not have access to this private channel");
        }
        return channel;
    }

    private void verifyDmMembership(Long conversationId, User user) {
        if (!conversationRepository.existsById(conversationId)) {
            throw new ResourceNotFoundException("DirectConversation", "id", conversationId);
        }
        if (!dmMembershipRepository.existsByConversationIdAndUserId(conversationId, user.getId())) {
            throw new AccessDeniedException("You are not a participant of conversation " + conversationId);
        }
    }
}

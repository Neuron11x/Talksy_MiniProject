package com.talksy.controller;

import com.talksy.dto.ConversationInsightDto;
import com.talksy.dto.ConversationSummaryDto;
import com.talksy.dto.UpdateInsightStatusRequest;
import com.talksy.entity.User;
import com.talksy.service.intelligence.ConversationInsightQueryService;
import com.talksy.service.intelligence.ConversationSummaryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import com.talksy.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

/**
 * REST endpoints for Conversation Intelligence.
 *
 * <h2>Channel endpoints</h2>
 * <pre>
 * GET  /api/workspaces/{workspaceId}/channels/{channelId}/insights
 * GET  /api/workspaces/{workspaceId}/channels/{channelId}/summary
 * </pre>
 *
 * <h2>Direct-message endpoints</h2>
 * <pre>
 * GET  /api/dm/conversations/{conversationId}/insights
 * GET  /api/dm/conversations/{conversationId}/summary
 * </pre>
 *
 * <h2>Management</h2>
 * <pre>
 * PATCH /api/insights/{insightId}/status
 * </pre>
 *
 * <p>All endpoints require a valid Bearer JWT.  Authorization is enforced by
 * {@link ConversationInsightQueryService}.
 *
 * <p><strong>Note:</strong> Summary endpoints return extractive results based on persisted
 * rule-based analysis — this is NOT generative AI.
 */
@RestController
public class InsightController {

    private final ConversationInsightQueryService queryService;
    private final ConversationSummaryService conversationSummaryService;
    private final UserRepository userRepository;

    public InsightController(ConversationInsightQueryService queryService,
                             UserRepository userRepository) {
        this(queryService, null, userRepository);
    }

    @Autowired
    public InsightController(ConversationInsightQueryService queryService,
                             ConversationSummaryService conversationSummaryService,
                             UserRepository userRepository) {
        this.queryService = queryService;
        this.conversationSummaryService = conversationSummaryService;
        this.userRepository = userRepository;
    }

    // =========================================================================
    // Channel insights
    // =========================================================================

    @GetMapping("/api/workspaces/{workspaceId}/channels/{channelId}/insights")
    public ResponseEntity<List<ConversationInsightDto>> getChannelInsights(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = resolveUser(jwt);
        List<ConversationInsightDto> insights = queryService.getChannelInsights(workspaceId, channelId, currentUser);
        return ResponseEntity.ok(insights);
    }

    @GetMapping("/api/workspaces/{workspaceId}/channels/{channelId}/summary")
    public ResponseEntity<List<ConversationInsightDto>> getChannelSummary(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = resolveUser(jwt);
        List<ConversationInsightDto> summary = queryService.getChannelSummary(workspaceId, channelId, currentUser);
        return ResponseEntity.ok(summary);
    }

    @PostMapping("/api/workspaces/{workspaceId}/channels/{channelId}/conversation-summary")
    public ResponseEntity<ConversationSummaryDto> generateChannelConversationSummary(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(conversationSummaryService.summarizeChannel(workspaceId, channelId, currentUser));
    }

    // =========================================================================
    // DM insights
    // =========================================================================

    @GetMapping("/api/dm/conversations/{conversationId}/insights")
    public ResponseEntity<List<ConversationInsightDto>> getDmInsights(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = resolveUser(jwt);
        List<ConversationInsightDto> insights = queryService.getDmInsights(conversationId, currentUser);
        return ResponseEntity.ok(insights);
    }

    @GetMapping("/api/dm/conversations/{conversationId}/summary")
    public ResponseEntity<List<ConversationInsightDto>> getDmSummary(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = resolveUser(jwt);
        List<ConversationInsightDto> summary = queryService.getDmSummary(conversationId, currentUser);
        return ResponseEntity.ok(summary);
    }

    @PostMapping("/api/dm/conversations/{conversationId}/conversation-summary")
    public ResponseEntity<ConversationSummaryDto> generateDmConversationSummary(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(conversationSummaryService.summarizeDirectConversation(conversationId, currentUser));
    }

    // =========================================================================
    // Review management
    // =========================================================================

    @PatchMapping("/api/insights/{insightId}/status")
    public ResponseEntity<ConversationInsightDto> updateInsightStatus(
            @PathVariable Long insightId,
            @RequestBody UpdateInsightStatusRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = resolveUser(jwt);
        ConversationInsightDto updated = queryService.updateStatus(insightId, request, currentUser);
        return ResponseEntity.ok(updated);
    }

    // =========================================================================
    // Helper
    // =========================================================================

    private User resolveUser(Jwt jwt) {
        String email = jwt.getSubject();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("User not found: " + email));
    }
}

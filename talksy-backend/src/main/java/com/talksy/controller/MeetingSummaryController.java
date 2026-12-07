package com.talksy.controller;

import com.talksy.dto.MeetingSummaryDto;
import com.talksy.entity.User;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.intelligence.GroqMeetingSummaryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/meetings/{meetingId}")
public class MeetingSummaryController {

    private final GroqMeetingSummaryService summaryService;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final CurrentUserResolver currentUserResolver;

    public MeetingSummaryController(GroqMeetingSummaryService summaryService,
                                    WorkspaceMembershipRepository workspaceMembershipRepository,
                                    CurrentUserResolver currentUserResolver) {
        this.summaryService = summaryService;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.currentUserResolver = currentUserResolver;
    }

    /**
     * Generate (or regenerate) a meeting summary.
     * Uses Groq AI if GROQ_API_KEY is set, otherwise falls back to deterministic extraction.
     */
    @PostMapping("/summary")
    public ResponseEntity<MeetingSummaryDto> generateSummary(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {

        requireMembership(workspaceId, jwt);
        MeetingSummaryDto dto = summaryService.generateAndPersist(workspaceId, meetingId);
        return ResponseEntity.ok(dto);
    }

    /**
     * Get the persisted meeting summary (without regenerating).
     */
    @GetMapping("/summary")
    public ResponseEntity<MeetingSummaryDto> getSummary(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {

        requireMembership(workspaceId, jwt);
        return summaryService.getExisting(workspaceId, meetingId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private void requireMembership(Long workspaceId, Jwt jwt) {
        User user = currentUserResolver.resolve(jwt);
        boolean isMember = workspaceMembershipRepository
                .existsByWorkspaceIdAndUserId(workspaceId, user.getId());
        if (!isMember) {
            throw new AccessDeniedException("Not a member of this workspace");
        }
    }
}


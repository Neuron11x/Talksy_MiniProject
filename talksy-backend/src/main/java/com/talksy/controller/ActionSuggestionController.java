package com.talksy.controller;

import com.talksy.dto.AcceptActionSuggestionRequest;
import com.talksy.dto.ActionSuggestionDto;
import com.talksy.dto.RejectActionSuggestionRequest;
import com.talksy.dto.UpdateActionSuggestionRequest;
import com.talksy.entity.User;
import com.talksy.repository.UserRepository;
import com.talksy.service.intelligence.ActionSuggestionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class ActionSuggestionController {

    private final ActionSuggestionService actionSuggestionService;
    private final UserRepository userRepository;

    public ActionSuggestionController(ActionSuggestionService actionSuggestionService,
                                      UserRepository userRepository) {
        this.actionSuggestionService = actionSuggestionService;
        this.userRepository = userRepository;
    }

    @GetMapping("/api/workspaces/{workspaceId}/channels/{channelId}/action-suggestions")
    public ResponseEntity<List<ActionSuggestionDto>> getChannelSuggestions(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.getChannelSuggestions(workspaceId, channelId, currentUser));
    }

    @GetMapping("/api/dm/conversations/{conversationId}/action-suggestions")
    public ResponseEntity<List<ActionSuggestionDto>> getDmSuggestions(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.getDmSuggestions(conversationId, currentUser));
    }

    @GetMapping("/api/workspaces/{workspaceId}/action-suggestions")
    public ResponseEntity<List<ActionSuggestionDto>> getWorkspaceSuggestions(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.getWorkspaceSuggestions(workspaceId, currentUser));
    }

    @PatchMapping("/api/action-suggestions/{suggestionId}")
    public ResponseEntity<ActionSuggestionDto> updateSuggestion(
            @PathVariable Long suggestionId,
            @Valid @RequestBody UpdateActionSuggestionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.updateSuggestion(suggestionId, request, currentUser));
    }

    @PostMapping("/api/action-suggestions/{suggestionId}/accept")
    public ResponseEntity<ActionSuggestionDto> acceptSuggestion(
            @PathVariable Long suggestionId,
            @Valid @RequestBody(required = false) AcceptActionSuggestionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.acceptSuggestion(suggestionId, request, currentUser));
    }

    @PostMapping("/api/action-suggestions/{suggestionId}/reject")
    public ResponseEntity<ActionSuggestionDto> rejectSuggestion(
            @PathVariable Long suggestionId,
            @RequestBody(required = false) RejectActionSuggestionRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = resolveUser(jwt);
        return ResponseEntity.ok(actionSuggestionService.rejectSuggestion(suggestionId, request, currentUser));
    }

    private User resolveUser(Jwt jwt) {
        String email = jwt.getSubject();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new AccessDeniedException("User not found: " + email));
    }
}


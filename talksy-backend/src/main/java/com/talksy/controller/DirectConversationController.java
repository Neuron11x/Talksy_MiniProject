package com.talksy.controller;

import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.DirectConversationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/dm")
public class DirectConversationController {

    private final DirectConversationService directConversationService;
    private final CurrentUserResolver currentUserResolver;

    public DirectConversationController(DirectConversationService directConversationService,
                                        CurrentUserResolver currentUserResolver) {
        this.directConversationService = directConversationService;
        this.currentUserResolver = currentUserResolver;
    }

    /** List all direct conversations the authenticated user participates in. */
    @GetMapping("/conversations")
    public ResponseEntity<List<DirectConversationDto>> listConversations(
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(directConversationService.listConversations(currentUser));
    }

    /**
     * Create or retrieve a 1-to-1 direct conversation.
     * Returns 201 for new conversations and 200 when the existing conversation is reused.
     */
    @PostMapping("/conversations")
    public ResponseEntity<DirectConversationDto> getOrCreateConversation(
            @Valid @RequestBody CreateDirectConversationRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        DirectConversationService.ConversationResult result =
                directConversationService.getOrCreateConversation(request, currentUser);

        HttpStatus status = result.isNew() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.dto());
    }

    /** Get a specific direct conversation (must be a member). */
    @GetMapping("/conversations/{conversationId}")
    public ResponseEntity<DirectConversationDto> getConversation(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(directConversationService.getConversation(conversationId, currentUser));
    }

    /** Retrieve paginated messages in a direct conversation. */
    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<List<DirectMessageDto>> listMessages(
            @PathVariable Long conversationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(directConversationService.listMessages(conversationId, page, size, currentUser));
    }

    /** Send a direct message. */
    @PostMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<DirectMessageDto> sendMessage(
            @PathVariable Long conversationId,
            @Valid @RequestBody SendDirectMessageRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        DirectMessageDto saved = directConversationService.sendMessage(conversationId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    /**
     * Mark a received direct message as read.
     * Only the recipient (non-sender) may mark a message as read.
     */
    @PatchMapping("/conversations/{conversationId}/messages/{messageId}/read")
    public ResponseEntity<DirectMessageDto> markAsRead(
            @PathVariable Long conversationId,
            @PathVariable Long messageId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        DirectMessageDto updated = directConversationService.markAsRead(conversationId, messageId, currentUser);
        return ResponseEntity.ok(updated);
    }
}

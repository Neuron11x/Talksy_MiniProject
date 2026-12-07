package com.talksy.controller;

import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.ChannelService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/channels")
public class ChannelController {

    private final ChannelService channelService;
    private final CurrentUserResolver currentUserResolver;

    public ChannelController(ChannelService channelService, CurrentUserResolver currentUserResolver) {
        this.channelService = channelService;
        this.currentUserResolver = currentUserResolver;
    }

    /** List channels accessible to the authenticated user in the workspace. */
    @GetMapping
    public ResponseEntity<List<ChannelDto>> listChannels(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(channelService.listChannels(workspaceId, currentUser));
    }

    /** Create a new channel. Requires OWNER or ADMIN workspace membership. */
    @PostMapping
    public ResponseEntity<ChannelDto> createChannel(
            @PathVariable Long workspaceId,
            @Valid @RequestBody CreateChannelRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ChannelDto created = channelService.createChannel(workspaceId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /** Get channel details. Respects private-channel access. */
    @GetMapping("/{channelId}")
    public ResponseEntity<ChannelDto> getChannel(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(channelService.getChannel(workspaceId, channelId, currentUser));
    }

    /** List members of a channel. */
    @GetMapping("/{channelId}/members")
    public ResponseEntity<List<UserSummaryDto>> listMembers(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(channelService.listMembers(workspaceId, channelId, currentUser));
    }

    /** Add a workspace member to a channel. Requires channel/workspace admin. */
    @PostMapping("/{channelId}/members")
    public ResponseEntity<Void> addMember(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @Valid @RequestBody AddChannelMemberRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        channelService.addMember(workspaceId, channelId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /** Remove a member from a channel. Users may remove themselves; admins may remove others. */
    @DeleteMapping("/{channelId}/members/{userId}")
    public ResponseEntity<Void> removeMember(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @PathVariable Long userId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        channelService.removeMember(workspaceId, channelId, userId, currentUser);
        return ResponseEntity.noContent().build();
    }

    /** Retrieve paginated messages for a channel. */
    @GetMapping("/{channelId}/messages")
    public ResponseEntity<List<ChannelMessageDto>> listMessages(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(channelService.listMessages(workspaceId, channelId, page, size, currentUser));
    }

    /** Send a message to a channel. */
    @PostMapping("/{channelId}/messages")
    public ResponseEntity<ChannelMessageDto> sendMessage(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @Valid @RequestBody SendChannelMessageRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ChannelMessageDto saved = channelService.sendMessage(workspaceId, channelId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }
}

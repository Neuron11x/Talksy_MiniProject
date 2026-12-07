package com.talksy.controller;

import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.PresenceService;
import com.talksy.service.WorkspaceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces")
public class WorkspaceController {

    private final WorkspaceService workspaceService;
    private final PresenceService presenceService;
    private final CurrentUserResolver currentUserResolver;

    public WorkspaceController(
            WorkspaceService workspaceService,
            PresenceService presenceService,
            CurrentUserResolver currentUserResolver) {
        this.workspaceService = workspaceService;
        this.presenceService = presenceService;
        this.currentUserResolver = currentUserResolver;
    }

    /**
     * Lists all workspaces the authenticated user is a member of.
     */
    @GetMapping
    public ResponseEntity<List<UserDto.WorkspaceSummary>> listMyWorkspaces(@AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(workspaceService.listUserWorkspaces(currentUser));
    }

    /**
     * Validates membership and switches/selects the active workspace for the authenticated user.
     */
    @PostMapping("/{workspaceId}/select")
    public ResponseEntity<UserDto> selectWorkspace(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(workspaceService.selectWorkspace(workspaceId, currentUser));
    }

    /**
     * Creates a new workspace for the authenticated user (e.g. Case C no-workspace onboarding or multi-workspace creation).
     */
    @PostMapping
    public ResponseEntity<UserDto> createWorkspace(
            @Valid @RequestBody CreateWorkspaceRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.status(HttpStatus.CREATED).body(workspaceService.createWorkspace(request, currentUser));
    }

    /**
     * Joins an existing workspace using an invitation code for the authenticated user.
     */
    @PostMapping("/join")
    public ResponseEntity<UserDto> joinWorkspace(
            @Valid @RequestBody JoinWorkspaceRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(workspaceService.joinWorkspace(request, currentUser));
    }

    /**
     * Lists members of the given workspace.
     */
    @GetMapping("/{workspaceId}/members")
    public ResponseEntity<List<UserSummaryDto>> getWorkspaceMembers(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        List<UserSummaryDto> members = workspaceService.getWorkspaceMembers(workspaceId, currentUser);
        return ResponseEntity.ok(members);
    }

    /**
     * Searches registered Talksy users who are NOT yet members of this workspace.
     */
    @GetMapping("/{workspaceId}/users/search")
    public ResponseEntity<List<UserSummaryDto>> searchUsersToAdd(
            @PathVariable Long workspaceId,
            @RequestParam(required = false, defaultValue = "") String query,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(workspaceService.searchUsersToAdd(workspaceId, query, currentUser));
    }

    /**
     * Adds an existing registered user to the workspace.
     */
    @PostMapping("/{workspaceId}/members")
    public ResponseEntity<UserSummaryDto> addWorkspaceMember(
            @PathVariable Long workspaceId,
            @Valid @RequestBody AddWorkspaceMemberRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        UserSummaryDto added = workspaceService.addWorkspaceMember(workspaceId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(added);
    }

    /**
     * Removes a member from the workspace.
     */
    @DeleteMapping("/{workspaceId}/members/{userId}")
    public ResponseEntity<Void> removeWorkspaceMember(
            @PathVariable Long workspaceId,
            @PathVariable Long userId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        workspaceService.removeWorkspaceMember(workspaceId, userId, currentUser);
        return ResponseEntity.noContent().build();
    }

    /**
     * Creates a workspace invitation code/link.
     */
    @PostMapping("/{workspaceId}/invitations")
    public ResponseEntity<WorkspaceInvitationDto> createInvitation(
            @PathVariable Long workspaceId,
            @Valid @RequestBody CreateWorkspaceInvitationRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        WorkspaceInvitationDto invitation = workspaceService.createInvitation(workspaceId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(invitation);
    }

    /**
     * Lists all workspace invitations.
     */
    @GetMapping("/{workspaceId}/invitations")
    public ResponseEntity<List<WorkspaceInvitationDto>> listInvitations(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        return ResponseEntity.ok(workspaceService.listInvitations(workspaceId, currentUser));
    }

    /**
     * Returns the current presence snapshot for all members of the given workspace.
     */
    @GetMapping("/{workspaceId}/presence")
    public ResponseEntity<List<UserPresenceDto>> getWorkspacePresence(
            @PathVariable Long workspaceId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        List<UserPresenceDto> presence = presenceService.getWorkspacePresence(workspaceId, currentUser);
        return ResponseEntity.ok(presence);
    }
}

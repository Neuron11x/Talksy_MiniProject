package com.talksy.service;

import com.talksy.dto.AddWorkspaceMemberRequest;
import com.talksy.dto.CreateWorkspaceInvitationRequest;
import com.talksy.dto.CreateWorkspaceRequest;
import com.talksy.dto.JoinWorkspaceRequest;
import com.talksy.dto.UserDto;
import com.talksy.dto.UserSummaryDto;
import com.talksy.dto.WorkspaceInvitationDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final WorkspaceInvitationRepository workspaceInvitationRepository;
    private final UserRepository userRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;

    @org.springframework.beans.factory.annotation.Autowired
    public WorkspaceService(WorkspaceRepository workspaceRepository,
                            WorkspaceMembershipRepository workspaceMembershipRepository,
                            WorkspaceInvitationRepository workspaceInvitationRepository,
                            UserRepository userRepository,
                            ChannelRepository channelRepository,
                            ChannelMembershipRepository channelMembershipRepository) {
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.workspaceInvitationRepository = workspaceInvitationRepository;
        this.userRepository = userRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
    }

    /**
     * Backward-compatible constructor for test suites.
     */
    public WorkspaceService(WorkspaceRepository workspaceRepository,
                            WorkspaceMembershipRepository workspaceMembershipRepository) {
        this(workspaceRepository, workspaceMembershipRepository, null, null, null, null);
    }

    /**
     * Lists all workspaces the current user belongs to, strictly from actual WorkspaceMembership records.
     */
    @Transactional(readOnly = true)
    public List<UserDto.WorkspaceSummary> listUserWorkspaces(User currentUser) {
        return getAuthorizedMemberships(currentUser.getId()).stream()
                .filter(wm -> wm.getWorkspace() != null)
                .map(wm -> toWorkspaceSummary(wm.getWorkspace(), wm.getRole()))
                .toList();
    }

    /**
     * Validates that the current user is an active member of workspaceId and returns an updated UserDto
     * anchored to that selected workspace and its membership role.
     */
    @Transactional(readOnly = true)
    public UserDto selectWorkspace(Long workspaceId, User currentUser) {
        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        WorkspaceMembership membership = workspaceMembershipRepository
                .findByWorkspaceIdAndUserId(workspaceId, currentUser.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "Access denied: you are not a member of workspace id " + workspaceId));

        List<WorkspaceMembership> memberships = getAuthorizedMemberships(currentUser.getId());
        return buildUserDto(currentUser, workspace, membership.getRole(), memberships);
    }

    /**
     * Creates a new workspace for an already-authenticated user (supports no-workspace onboarding or multi-workspace creation).
     */
    @Transactional
    public UserDto createWorkspace(CreateWorkspaceRequest request, User currentUser) {
        String slug = sanitizeSlug(request.getSlug());
        if (workspaceRepository.existsBySlug(slug)) {
            throw new IllegalArgumentException("A workspace with the URL '" + slug + "' is already taken");
        }

        Workspace workspace = new Workspace();
        workspace.setName(request.getName().trim());
        workspace.setSlug(slug);
        workspace.setOwner(currentUser);
        Workspace savedWorkspace = workspaceRepository.save(workspace);

        WorkspaceMembership membership = new WorkspaceMembership();
        membership.setWorkspace(savedWorkspace);
        membership.setUser(currentUser);
        membership.setRole("OWNER");
        workspaceMembershipRepository.save(membership);

        if (channelRepository != null && channelMembershipRepository != null) {
            Channel general = new Channel();
            general.setWorkspace(savedWorkspace);
            general.setName("general");
            general.setTopic("General workspace discussion");
            general.setIsPrivate(false);
            general.setCreatedBy(currentUser);
            Channel savedGeneral = channelRepository.save(general);

            ChannelMembership generalCm = new ChannelMembership();
            generalCm.setChannel(savedGeneral);
            generalCm.setUser(currentUser);
            generalCm.setRole("ADMIN");
            channelMembershipRepository.save(generalCm);
        }

        List<WorkspaceMembership> memberships = getAuthorizedMemberships(currentUser.getId());
        return buildUserDto(currentUser, savedWorkspace, "OWNER", memberships);
    }

    /**
     * Joins an existing workspace using a valid invitation code for an already-authenticated user.
     */
    @Transactional
    public UserDto joinWorkspace(JoinWorkspaceRequest request, User currentUser) {
        if (workspaceInvitationRepository == null) {
            throw new IllegalStateException("Invitation service is not available");
        }
        String code = request.getInviteCode().trim();
        WorkspaceInvitation invitation = workspaceInvitationRepository.findByInvitationCodeWithWorkspace(code)
                .orElseThrow(() -> new IllegalArgumentException("Invalid invitation code: " + code));

        if (!invitation.isValid()) {
            throw new IllegalArgumentException("This invitation code has expired or reached its maximum usage limit");
        }

        if (invitation.getInvitedEmail() != null && !invitation.getInvitedEmail().isBlank()
                && !invitation.getInvitedEmail().equalsIgnoreCase(currentUser.getEmail())) {
            throw new AccessDeniedException("This invitation was issued for a different email address");
        }

        Workspace workspace = invitation.getWorkspace();
        if (workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspace.getId(), currentUser.getId())) {
            throw new IllegalArgumentException("You are already a member of " + workspace.getName());
        }

        String role = invitation.getRole() != null ? invitation.getRole() : "MEMBER";
        WorkspaceMembership membership = new WorkspaceMembership();
        membership.setWorkspace(workspace);
        membership.setUser(currentUser);
        membership.setRole(role);
        workspaceMembershipRepository.save(membership);

        if (channelRepository != null && channelMembershipRepository != null) {
            List<Channel> publicChannels = channelRepository.findByWorkspaceIdAndIsPrivateFalse(workspace.getId());
            for (Channel ch : publicChannels) {
                if (!channelMembershipRepository.existsByChannelIdAndUserId(ch.getId(), currentUser.getId())) {
                    ChannelMembership cm = new ChannelMembership();
                    cm.setChannel(ch);
                    cm.setUser(currentUser);
                    cm.setRole("MEMBER");
                    channelMembershipRepository.save(cm);
                }
            }
        }

        invitation.setUsesCount(invitation.getUsesCount() + 1);
        workspaceInvitationRepository.save(invitation);

        List<WorkspaceMembership> memberships = getAuthorizedMemberships(currentUser.getId());
        return buildUserDto(currentUser, workspace, role, memberships);
    }

    /**
     * Lists eligible members of a workspace, verifying the requesting user's membership.
     */
    @Transactional(readOnly = true)
    public List<UserSummaryDto> getWorkspaceMembers(Long workspaceId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByWorkspaceIdWithUser(workspaceId);

        return memberships.stream()
                .map(wm -> toUserSummaryDto(wm.getUser(), wm.getRole()))
                .toList();
    }

    /**
     * Searches registered users in Talksy who are NOT yet members of this workspace.
     * Accessible to workspace owners and admins.
     */
    @Transactional(readOnly = true)
    public List<UserSummaryDto> searchUsersToAdd(Long workspaceId, String query, User currentUser) {
        requireAdminOrOwner(workspaceId, currentUser);

        String trimmedQuery = query != null ? query.trim() : "";
        List<User> matchingUsers = userRepository.searchUsersNotInWorkspace(trimmedQuery, workspaceId);

        return matchingUsers.stream()
                .map(u -> toUserSummaryDto(u, null))
                .toList();
    }

    /**
     * Adds an existing registered user to the workspace.
     * Automatically adds them to all public channels in the workspace.
     */
    @Transactional
    public UserSummaryDto addWorkspaceMember(Long workspaceId, AddWorkspaceMemberRequest request, User currentUser) {
        requireAdminOrOwner(workspaceId, currentUser);

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        Long targetUserId = request.getUserId();
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetUserId));

        if (workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, targetUserId)) {
            throw new IllegalArgumentException("User " + targetUser.getEmail() + " is already a member of this workspace");
        }

        String role = (request.getRole() != null && !request.getRole().isBlank())
                ? request.getRole().toUpperCase(Locale.ROOT)
                : "MEMBER";

        WorkspaceMembership membership = new WorkspaceMembership();
        membership.setWorkspace(workspace);
        membership.setUser(targetUser);
        membership.setRole(role);
        workspaceMembershipRepository.save(membership);

        // Add user to all public channels in this workspace
        List<Channel> publicChannels = channelRepository.findByWorkspaceIdAndIsPrivateFalse(workspaceId);
        for (Channel ch : publicChannels) {
            if (!channelMembershipRepository.existsByChannelIdAndUserId(ch.getId(), targetUserId)) {
                ChannelMembership cm = new ChannelMembership();
                cm.setChannel(ch);
                cm.setUser(targetUser);
                cm.setRole("MEMBER");
                channelMembershipRepository.save(cm);
            }
        }

        return toUserSummaryDto(targetUser, role);
    }

    /**
     * Removes a member from the workspace.
     */
    @Transactional
    public void removeWorkspaceMember(Long workspaceId, Long targetUserId, User currentUser) {
        requireAdminOrOwner(workspaceId, currentUser);

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        if (workspace.getOwner() != null && workspace.getOwner().getId().equals(targetUserId)) {
            throw new AccessDeniedException("Cannot remove the owner of the workspace");
        }

        WorkspaceMembership wm = workspaceMembershipRepository.findByWorkspaceIdAndUserId(workspaceId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkspaceMembership", "userId", targetUserId));

        // Remove channel memberships in this workspace
        List<Channel> workspaceChannels = channelRepository.findByWorkspaceId(workspaceId);
        for (Channel ch : workspaceChannels) {
            channelMembershipRepository.findByChannelIdAndUserId(ch.getId(), targetUserId)
                    .ifPresent(channelMembershipRepository::delete);
        }

        workspaceMembershipRepository.delete(wm);
    }

    /**
     * Generates a new workspace invitation link/code.
     */
    @Transactional
    public WorkspaceInvitationDto createInvitation(Long workspaceId, CreateWorkspaceInvitationRequest request, User currentUser) {
        requireAdminOrOwner(workspaceId, currentUser);

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        String code = "INV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);

        int days = (request.getExpiresInDays() != null && request.getExpiresInDays() > 0)
                ? request.getExpiresInDays()
                : 7;

        WorkspaceInvitation invitation = new WorkspaceInvitation();
        invitation.setWorkspace(workspace);
        invitation.setInvitationCode(code);
        invitation.setInviter(currentUser);
        invitation.setInvitedEmail(request.getInvitedEmail() != null ? request.getInvitedEmail().trim().toLowerCase(Locale.ROOT) : null);
        invitation.setRole(request.getRole() != null ? request.getRole().toUpperCase(Locale.ROOT) : "MEMBER");
        invitation.setMaxUses(request.getMaxUses() != null ? request.getMaxUses() : 10);
        invitation.setExpiresAt(Instant.now().plus(days, ChronoUnit.DAYS));

        WorkspaceInvitation saved = workspaceInvitationRepository.save(invitation);
        return toInvitationDto(saved);
    }

    /**
     * Lists all invitations for the workspace.
     */
    @Transactional(readOnly = true)
    public List<WorkspaceInvitationDto> listInvitations(Long workspaceId, User currentUser) {
        requireAdminOrOwner(workspaceId, currentUser);
        return workspaceInvitationRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId)
                .stream()
                .map(this::toInvitationDto)
                .toList();
    }

    /**
     * Public method to validate and retrieve invitation info by code.
     */
    @Transactional(readOnly = true)
    public WorkspaceInvitationDto getInvitationByCode(String code) {
        WorkspaceInvitation invitation = workspaceInvitationRepository.findByInvitationCodeWithWorkspace(code.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Invitation", "code", code));

        if (!invitation.isValid()) {
            throw new IllegalArgumentException("This workspace invitation has expired or reached its maximum usage limit");
        }

        return toInvitationDto(invitation);
    }

    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace id " + workspaceId);
        }
    }

    private void requireAdminOrOwner(Long workspaceId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        WorkspaceMembership wm = workspaceMembershipRepository
                .findByWorkspaceIdAndUserId(workspaceId, currentUser.getId())
                .orElseThrow(() -> new AccessDeniedException("You are not a member of this workspace"));

        String role = wm.getRole();
        if (!"OWNER".equalsIgnoreCase(role) && !"ADMIN".equalsIgnoreCase(role)) {
            throw new AccessDeniedException("Only workspace owners and administrators can perform this action");
        }
    }

    private List<WorkspaceMembership> getAuthorizedMemberships(Long userId) {
        List<WorkspaceMembership> withWs = workspaceMembershipRepository.findByUserIdWithWorkspace(userId);
        if (withWs != null && !withWs.isEmpty()) {
            return withWs;
        }
        List<WorkspaceMembership> fallback = workspaceMembershipRepository.findByUserId(userId);
        return fallback != null ? fallback : List.of();
    }

    private UserDto.WorkspaceSummary toWorkspaceSummary(Workspace w, String role) {
        UserDto.WorkspaceSummary summary = new UserDto.WorkspaceSummary();
        summary.setId(w.getId());
        summary.setName(w.getName());
        summary.setSlug(w.getSlug());
        summary.setRole(role);
        return summary;
    }

    private UserDto buildUserDto(User user, Workspace activeWorkspace, String activeRole, List<WorkspaceMembership> memberships) {
        UserDto dto = new UserDto();
        dto.setId(user.getId());
        dto.setEmail(user.getEmail());
        dto.setFullName(user.getFullName());
        dto.setDisplayName(user.getDisplayName());
        dto.setBio(user.getBio());
        dto.setInitials(user.getInitials());
        dto.setAvatarColor(user.getAvatarColor());
        dto.setAvatarUrl(user.getAvatarUrl());
        dto.setRole(activeRole != null && !activeRole.isBlank() ? activeRole : user.getRole());
        dto.setStatus(user.getStatus());

        java.util.Map<Long, UserDto.WorkspaceSummary> summaryMap = new java.util.LinkedHashMap<>();
        if (memberships != null) {
            for (WorkspaceMembership wm : memberships) {
                if (wm != null && wm.getWorkspace() != null && wm.getWorkspace().getId() != null) {
                    summaryMap.putIfAbsent(wm.getWorkspace().getId(), toWorkspaceSummary(wm.getWorkspace(), wm.getRole()));
                }
            }
        }
        if (activeWorkspace != null) {
            UserDto.WorkspaceSummary activeSummary = toWorkspaceSummary(activeWorkspace, dto.getRole());
            if (activeWorkspace.getId() != null) {
                summaryMap.putIfAbsent(activeWorkspace.getId(), activeSummary);
            }
            dto.setWorkspace(activeSummary);
        }
        dto.setWorkspaces(new java.util.ArrayList<>(summaryMap.values()));
        return dto;
    }

    private String sanitizeSlug(String raw) {
        String slug = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-+", "-");
        if (slug.startsWith("-")) slug = slug.substring(1);
        if (slug.endsWith("-")) slug = slug.substring(0, slug.length() - 1);
        return slug.isEmpty() ? "workspace" : slug;
    }

    private UserSummaryDto toUserSummaryDto(User u, String role) {
        return new UserSummaryDto(
                u.getId(),
                u.getEmail(),
                u.getFullName(),
                u.getDisplayName(),
                u.getInitials(),
                u.getAvatarColor(),
                u.getAvatarUrl(),
                role
        );
    }

    private WorkspaceInvitationDto toInvitationDto(WorkspaceInvitation inv) {
        WorkspaceInvitationDto dto = new WorkspaceInvitationDto();
        dto.setId(inv.getId());
        dto.setWorkspaceId(inv.getWorkspace().getId());
        dto.setWorkspaceName(inv.getWorkspace().getName());
        dto.setWorkspaceSlug(inv.getWorkspace().getSlug());
        dto.setInvitationCode(inv.getInvitationCode());
        dto.setInvitedEmail(inv.getInvitedEmail());
        dto.setRole(inv.getRole());
        dto.setMaxUses(inv.getMaxUses());
        dto.setUsesCount(inv.getUsesCount());
        dto.setExpiresAt(inv.getExpiresAt());
        dto.setCreatedAt(inv.getCreatedAt());
        dto.setValid(inv.isValid());
        return dto;
    }
}

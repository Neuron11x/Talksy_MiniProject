package com.talksy.service;

import com.talksy.dto.*;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import com.talksy.service.intelligence.ConversationInsightService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Service
public class ChannelService {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;

    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final ChannelMessageRepository channelMessageRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final UserRepository userRepository;
    private final ConversationInsightService conversationInsightService;

    public ChannelService(ChannelRepository channelRepository,
                          ChannelMembershipRepository channelMembershipRepository,
                          ChannelMessageRepository channelMessageRepository,
                          WorkspaceRepository workspaceRepository,
                          WorkspaceMembershipRepository workspaceMembershipRepository,
                          UserRepository userRepository,
                          ConversationInsightService conversationInsightService) {
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.channelMessageRepository = channelMessageRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.userRepository = userRepository;
        this.conversationInsightService = conversationInsightService;
    }

    // -------------------------------------------------------------------------
    // Channel CRUD
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChannelDto> listChannels(Long workspaceId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        return channelRepository.findAccessibleChannels(workspaceId, currentUser.getId())
                .stream().map(this::toChannelDto).toList();
    }

    @Transactional
    public ChannelDto createChannel(Long workspaceId, CreateChannelRequest request, User currentUser) {
        WorkspaceMembership membership = workspaceMembershipRepository
                .findByWorkspaceIdAndUserId(workspaceId, currentUser.getId())
                .orElseThrow(() -> new AccessDeniedException("You are not a member of workspace id " + workspaceId));

        // Only OWNER or ADMIN can create channels
        if (!isAdminOrOwner(membership.getRole())) {
            throw new AccessDeniedException("Only workspace owners and admins can create channels");
        }

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        String normalizedName = request.getName().trim().toLowerCase().replaceAll("\\s+", "-");
        if (channelRepository.existsByWorkspaceIdAndName(workspaceId, normalizedName)) {
            throw new IllegalArgumentException("A channel named '" + normalizedName + "' already exists in this workspace");
        }

        Channel channel = new Channel();
        channel.setWorkspace(workspace);
        channel.setName(normalizedName);
        channel.setTopic(request.getTopic());
        channel.setIsPrivate(request.getIsPrivate() != null ? request.getIsPrivate() : false);
        channel.setCreatedBy(currentUser);

        Channel saved = channelRepository.save(channel);

        // Creator becomes ADMIN member of the channel
        ChannelMembership cm = new ChannelMembership();
        cm.setChannel(saved);
        cm.setUser(currentUser);
        cm.setRole("ADMIN");
        channelMembershipRepository.save(cm);

        // Add additional initial members if specified
        if (request.getMemberIds() != null) {
            for (Long memberId : request.getMemberIds()) {
                if (memberId == null || memberId.equals(currentUser.getId())) continue;
                if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, memberId)) {
                    continue;
                }
                if (!channelMembershipRepository.existsByChannelIdAndUserId(saved.getId(), memberId)) {
                    User memberUser = userRepository.findById(memberId).orElse(null);
                    if (memberUser != null) {
                        ChannelMembership memberCm = new ChannelMembership();
                        memberCm.setChannel(saved);
                        memberCm.setUser(memberUser);
                        memberCm.setRole("MEMBER");
                        channelMembershipRepository.save(memberCm);
                    }
                }
            }
        }

        return toChannelDto(saved);
    }

    @Transactional(readOnly = true)
    public ChannelDto getChannel(Long workspaceId, Long channelId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);
        verifyChannelAccess(channel, currentUser.getId());
        return toChannelDto(channel);
    }

    // -------------------------------------------------------------------------
    // Channel Membership Management
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<UserSummaryDto> listMembers(Long workspaceId, Long channelId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);
        verifyChannelAccess(channel, currentUser.getId());

        return channelMembershipRepository.findByChannelIdWithUser(channelId).stream()
                .map(cm -> {
                    User u = cm.getUser();
                    return new UserSummaryDto(
                            u.getId(),
                            u.getEmail(),
                            u.getFullName(),
                            u.getDisplayName(),
                            u.getInitials(),
                            u.getAvatarColor(),
                            u.getAvatarUrl(),
                            cm.getRole()
                    );
                })
                .toList();
    }

    @Transactional
    public void addMember(Long workspaceId, Long channelId, AddChannelMemberRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);

        // Only channel ADMIN or workspace OWNER/ADMIN may manage channel members
        requireChannelAdmin(channel, workspaceId, currentUser);

        Long targetUserId = request.getUserId();
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, targetUserId)) {
            throw new IllegalArgumentException("User " + targetUserId + " is not a member of this workspace");
        }

        if (channelMembershipRepository.existsByChannelIdAndUserId(channelId, targetUserId)) {
            throw new IllegalArgumentException("User " + targetUserId + " is already a member of this channel");
        }

        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetUserId));

        ChannelMembership cm = new ChannelMembership();
        cm.setChannel(channel);
        cm.setUser(targetUser);
        cm.setRole("MEMBER");
        channelMembershipRepository.save(cm);
    }

    @Transactional
    public void removeMember(Long workspaceId, Long channelId, Long targetUserId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);

        // Allow self-removal; otherwise require channel/workspace admin
        if (!currentUser.getId().equals(targetUserId)) {
            requireChannelAdmin(channel, workspaceId, currentUser);
        }

        ChannelMembership membership = channelMembershipRepository
                .findByChannelIdAndUserId(channelId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("ChannelMembership",
                        "channelId+userId", channelId + "+" + targetUserId));

        channelMembershipRepository.delete(membership);
    }

    // -------------------------------------------------------------------------
    // Channel Messages
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ChannelMessageDto> listMessages(Long workspaceId, Long channelId, int page, int size, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);
        verifyChannelAccess(channel, currentUser.getId());

        int clampedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        Page<com.talksy.entity.ChannelMessage> pageResult = channelMessageRepository
                .findPageByChannelId(channelId, PageRequest.of(page, clampedSize));

        // Reverse so oldest-first (UI chat order), then map
        List<com.talksy.entity.ChannelMessage> msgs = pageResult.getContent();
        return msgs.reversed().stream().map(this::toChannelMessageDto).toList();
    }

    @Transactional
    public ChannelMessageDto sendMessage(Long workspaceId, Long channelId, SendChannelMessageRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Channel channel = getChannelInWorkspace(workspaceId, channelId);
        verifyChannelAccess(channel, currentUser.getId());

        com.talksy.entity.ChannelMessage message = new com.talksy.entity.ChannelMessage();
        message.setChannel(channel);
        message.setSender(currentUser);
        String text = request.getContent() != null ? request.getContent().trim() : "";
        if (text.isEmpty() && request.getAttachmentUrl() != null) {
            text = request.getAttachmentName() != null ? request.getAttachmentName() : "Attachment";
        }
        message.setContent(text);
        message.setAttachmentUrl(request.getAttachmentUrl());
        message.setAttachmentName(request.getAttachmentName());
        message.setAttachmentType(request.getAttachmentType());
        message.setAttachmentSize(request.getAttachmentSize());
        message.setIsAiProcessed(false);

        com.talksy.entity.ChannelMessage saved = channelMessageRepository.save(message);
        // Trigger async intelligence analysis after the transaction commits.
        // Analysis runs in a background thread — failures are logged, not propagated.
        Long savedId = saved.getId();
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    conversationInsightService.analyzeChannelMessageAsync(savedId);
                }
            });
        } else {
            conversationInsightService.analyzeChannelMessageAsync(savedId);
        }
        return toChannelMessageDto(saved);
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("You are not a member of workspace id " + workspaceId);
        }
    }

    private Channel getChannelInWorkspace(Long workspaceId, Long channelId) {
        Channel channel = channelRepository.findById(channelId)
                .orElseThrow(() -> new ResourceNotFoundException("Channel", "id", channelId));
        if (!channel.getWorkspace().getId().equals(workspaceId)) {
            // Avoid leaking channel existence across workspaces
            throw new ResourceNotFoundException("Channel", "id", channelId);
        }
        return channel;
    }

    private void verifyChannelAccess(Channel channel, Long userId) {
        if (Boolean.TRUE.equals(channel.getIsPrivate())
                && !channelMembershipRepository.existsByChannelIdAndUserId(channel.getId(), userId)) {
            throw new AccessDeniedException("You do not have access to this private channel");
        }
    }

    private void requireChannelAdmin(Channel channel, Long workspaceId, User currentUser) {
        boolean isChannelAdmin = channelMembershipRepository
                .findByChannelIdAndUserId(channel.getId(), currentUser.getId())
                .map(cm -> isAdminOrOwner(cm.getRole()))
                .orElse(false);

        if (!isChannelAdmin) {
            // Fall back: workspace OWNER/ADMIN may also manage channels
            boolean isWorkspaceAdmin = workspaceMembershipRepository
                    .findByWorkspaceIdAndUserId(workspaceId, currentUser.getId())
                    .map(wm -> isAdminOrOwner(wm.getRole()))
                    .orElse(false);
            if (!isWorkspaceAdmin) {
                throw new AccessDeniedException("Only channel or workspace administrators can manage channel members");
            }
        }
    }

    private boolean isAdminOrOwner(String role) {
        return "OWNER".equalsIgnoreCase(role) || "ADMIN".equalsIgnoreCase(role);
    }

    public ChannelDto toChannelDto(Channel channel) {
        ChannelDto dto = new ChannelDto();
        dto.setId(channel.getId());
        dto.setWorkspaceId(channel.getWorkspace() != null ? channel.getWorkspace().getId() : null);
        dto.setName(channel.getName());
        dto.setTopic(channel.getTopic());
        dto.setIsPrivate(channel.getIsPrivate());
        if (channel.getCreatedBy() != null) {
            dto.setCreatedBy(toUserSummaryDto(channel.getCreatedBy()));
        }
        dto.setCreatedAt(channel.getCreatedAt());
        dto.setUpdatedAt(channel.getUpdatedAt());
        return dto;
    }

    public ChannelMessageDto toChannelMessageDto(com.talksy.entity.ChannelMessage message) {
        ChannelMessageDto dto = new ChannelMessageDto();
        dto.setId(message.getId());
        dto.setChannelId(message.getChannel() != null ? message.getChannel().getId() : null);
        dto.setSender(toUserSummaryDto(message.getSender()));
        dto.setContent(message.getContent());
        dto.setAttachmentUrl(message.getAttachmentUrl());
        dto.setAttachmentName(message.getAttachmentName());
        dto.setAttachmentType(message.getAttachmentType());
        dto.setAttachmentSize(message.getAttachmentSize());
        dto.setCreatedAt(message.getCreatedAt());
        dto.setUpdatedAt(message.getUpdatedAt());
        return dto;
    }

    private UserSummaryDto toUserSummaryDto(User user) {
        return new UserSummaryDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getDisplayName(),
                user.getInitials(),
                user.getAvatarColor(),
                user.getAvatarUrl(),
                user.getRole()
        );
    }
}

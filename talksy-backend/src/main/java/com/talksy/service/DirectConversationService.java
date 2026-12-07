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
import java.util.Optional;

@Service
public class DirectConversationService {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;

    private final DirectConversationRepository conversationRepository;
    private final DirectConversationMembershipRepository membershipRepository;
    private final DirectMessageRepository messageRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final UserRepository userRepository;
    private final ConversationInsightService conversationInsightService;

    public DirectConversationService(DirectConversationRepository conversationRepository,
                                     DirectConversationMembershipRepository membershipRepository,
                                     DirectMessageRepository messageRepository,
                                     WorkspaceMembershipRepository workspaceMembershipRepository,
                                     UserRepository userRepository,
                                     ConversationInsightService conversationInsightService) {
        this.conversationRepository = conversationRepository;
        this.membershipRepository = membershipRepository;
        this.messageRepository = messageRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.userRepository = userRepository;
        this.conversationInsightService = conversationInsightService;
    }

    // -------------------------------------------------------------------------
    // Conversations
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<DirectConversationDto> listConversations(User currentUser) {
        List<DirectConversation> conversations = conversationRepository.findConversationsForUser(currentUser.getId());
        return conversations.stream().map(c -> toDto(c, currentUser.getId())).toList();
    }

    /**
     * Creates or retrieves an existing 1-to-1 conversation.
     * Returns (dto, true) if new, (dto, false) if pre-existing.
     */
    @Transactional
    public ConversationResult getOrCreateConversation(CreateDirectConversationRequest request, User currentUser) {
        Long participantId = request.getParticipantId();

        if (participantId.equals(currentUser.getId())) {
            throw new IllegalArgumentException("You cannot start a conversation with yourself");
        }

        User participant = userRepository.findById(participantId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", participantId));

        // Verify the two users share at least one workspace
        List<Long> currentUserWorkspaces = workspaceMembershipRepository
                .findByUserId(currentUser.getId())
                .stream().map(wm -> wm.getWorkspace().getId()).toList();

        List<Long> participantWorkspaces = workspaceMembershipRepository
                .findByUserId(participantId)
                .stream().map(wm -> wm.getWorkspace().getId()).toList();

        Optional<Long> sharedWorkspaceId = currentUserWorkspaces.stream()
                .filter(participantWorkspaces::contains)
                .findFirst();

        if (sharedWorkspaceId.isEmpty()) {
            throw new AccessDeniedException("You do not share a workspace with user " + participantId);
        }

        // Deduplication: return existing conversation if one exists
        Optional<DirectConversation> existing = conversationRepository
                .findExistingOneToOne(currentUser.getId(), participantId);

        if (existing.isPresent()) {
            DirectConversationDto dto = toDto(existing.get(), currentUser.getId());
            return new ConversationResult(dto, false);
        }

        // Create new conversation in the shared workspace
        Workspace workspace = new Workspace();
        workspace.setId(sharedWorkspaceId.get());

        DirectConversation conversation = new DirectConversation();
        conversation.setWorkspace(workspace);
        DirectConversation saved = conversationRepository.save(conversation);

        // Add both members
        DirectConversationMembership m1 = new DirectConversationMembership();
        m1.setConversation(saved);
        m1.setUser(currentUser);
        membershipRepository.save(m1);

        DirectConversationMembership m2 = new DirectConversationMembership();
        m2.setConversation(saved);
        m2.setUser(participant);
        membershipRepository.save(m2);

        // Re-fetch to get a proper entity
        DirectConversation full = conversationRepository.findById(saved.getId())
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", saved.getId()));

        return new ConversationResult(toDto(full, currentUser.getId()), true);
    }

    @Transactional(readOnly = true)
    public DirectConversationDto getConversation(Long conversationId, User currentUser) {
        DirectConversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", conversationId));
        requireMembership(conversationId, currentUser.getId());
        return toDto(conversation, currentUser.getId());
    }

    // -------------------------------------------------------------------------
    // Messages
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<DirectMessageDto> listMessages(Long conversationId, int page, int size, User currentUser) {
        conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", conversationId));
        requireMembership(conversationId, currentUser.getId());

        int clampedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        Page<DirectMessage> pageResult = messageRepository
                .findPageByConversationId(conversationId, PageRequest.of(page, clampedSize));

        // Reverse so oldest-first (UI chat order)
        List<DirectMessage> msgs = pageResult.getContent();
        return msgs.reversed().stream().map(this::toMessageDto).toList();
    }

    @Transactional
    public DirectMessageDto sendMessage(Long conversationId, SendDirectMessageRequest request, User currentUser) {
        DirectConversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", conversationId));
        requireMembership(conversationId, currentUser.getId());

        DirectMessage message = new DirectMessage();
        message.setConversation(conversation);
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
        message.setIsRead(false);

        DirectMessage saved = messageRepository.save(message);
        Long savedId = saved.getId();
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    conversationInsightService.analyzeDirectMessageAsync(savedId);
                }
            });
        } else {
            conversationInsightService.analyzeDirectMessageAsync(savedId);
        }
        return toMessageDto(saved);
    }


    @Transactional
    public DirectMessageDto markAsRead(Long conversationId, Long messageId, User currentUser) {
        conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectConversation", "id", conversationId));
        requireMembership(conversationId, currentUser.getId());

        DirectMessage message = messageRepository.findByIdAndConversationId(messageId, conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("DirectMessage", "id", messageId));

        // Only the recipient (non-sender) may mark a message as read
        if (message.getSender().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You cannot mark your own message as read");
        }

        message.setIsRead(true);
        DirectMessage saved = messageRepository.save(message);
        return toMessageDto(saved);
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private void requireMembership(Long conversationId, Long userId) {
        if (!membershipRepository.existsByConversationIdAndUserId(conversationId, userId)) {
            throw new AccessDeniedException("You are not a member of this conversation");
        }
    }

    private DirectConversationDto toDto(DirectConversation conversation, Long currentUserId) {
        DirectConversationDto dto = new DirectConversationDto();
        dto.setId(conversation.getId());
        dto.setWorkspaceId(conversation.getWorkspace() != null ? conversation.getWorkspace().getId() : null);
        dto.setCreatedAt(conversation.getCreatedAt());

        // Participants (eager via findByConversationIdWithUser)
        List<UserSummaryDto> participants = membershipRepository
                .findByConversationIdWithUser(conversation.getId())
                .stream()
                .map(m -> toUserSummaryDto(m.getUser()))
                .toList();
        dto.setParticipants(participants);

        // Last message preview
        Page<DirectMessage> lastPage = messageRepository.findLatestMessage(
                conversation.getId(), PageRequest.of(0, 1));
        if (!lastPage.isEmpty()) {
            dto.setLastMessage(toMessageDto(lastPage.getContent().get(0)));
        }

        // Unread count for the current user
        long unread = messageRepository.countUnreadForUser(conversation.getId(), currentUserId);
        dto.setUnreadCount(unread);

        return dto;
    }

    public DirectMessageDto toMessageDto(DirectMessage message) {
        DirectMessageDto dto = new DirectMessageDto();
        dto.setId(message.getId());
        dto.setConversationId(message.getConversation() != null ? message.getConversation().getId() : null);
        dto.setSender(toUserSummaryDto(message.getSender()));
        dto.setContent(message.getContent());
        dto.setAttachmentUrl(message.getAttachmentUrl());
        dto.setAttachmentName(message.getAttachmentName());
        dto.setAttachmentType(message.getAttachmentType());
        dto.setAttachmentSize(message.getAttachmentSize());
        dto.setIsRead(message.getIsRead());
        dto.setCreatedAt(message.getCreatedAt());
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

    /** Result type for getOrCreateConversation: holds dto and isNew flag. */
    public record ConversationResult(DirectConversationDto dto, boolean isNew) {}
}

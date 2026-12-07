package com.talksy.service;

import com.talksy.dto.*;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import com.talksy.service.intelligence.ConversationInsightService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DirectConversationServiceTest {

    @Mock private DirectConversationRepository conversationRepository;
    @Mock private DirectConversationMembershipRepository membershipRepository;
    @Mock private DirectMessageRepository messageRepository;
    @Mock private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Mock private UserRepository userRepository;
    @Mock private ConversationInsightService conversationInsightService;

    @InjectMocks
    private DirectConversationService service;

    private User alice;
    private User bob;
    private Workspace workspace;
    private DirectConversation conversation;
    private WorkspaceMembership aliceMembership;
    private WorkspaceMembership bobMembership;

    @BeforeEach
    void setUp() {
        alice = new User();
        alice.setId(1L);
        alice.setEmail("alice@talksy.local");
        alice.setFullName("Alice");

        bob = new User();
        bob.setId(2L);
        bob.setEmail("bob@talksy.local");
        bob.setFullName("Bob");

        workspace = new Workspace();
        workspace.setId(10L);
        workspace.setName("Test Workspace");

        conversation = new DirectConversation();
        conversation.setId(100L);
        conversation.setWorkspace(workspace);

        aliceMembership = new WorkspaceMembership();
        aliceMembership.setWorkspace(workspace);
        aliceMembership.setUser(alice);
        aliceMembership.setRole("MEMBER");

        bobMembership = new WorkspaceMembership();
        bobMembership.setWorkspace(workspace);
        bobMembership.setUser(bob);
        bobMembership.setRole("MEMBER");
    }

    // ----- listConversations -----

    @Test
    void listConversationsReturnsOnlyUserConversations() {
        when(conversationRepository.findConversationsForUser(1L)).thenReturn(List.of(conversation));
        when(membershipRepository.findByConversationIdWithUser(100L)).thenReturn(List.of());
        when(messageRepository.findLatestMessage(eq(100L), any(Pageable.class))).thenReturn(Page.empty());
        when(messageRepository.countUnreadForUser(100L, 1L)).thenReturn(0L);

        List<DirectConversationDto> result = service.listConversations(alice);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(100L);
    }

    // ----- getOrCreateConversation -----

    @Test
    void getOrCreateConversationReturnsExistingConversation() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(bob));
        when(workspaceMembershipRepository.findByUserId(1L)).thenReturn(List.of(aliceMembership));
        when(workspaceMembershipRepository.findByUserId(2L)).thenReturn(List.of(bobMembership));
        when(conversationRepository.findExistingOneToOne(1L, 2L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.findByConversationIdWithUser(100L)).thenReturn(List.of());
        when(messageRepository.findLatestMessage(eq(100L), any(Pageable.class))).thenReturn(Page.empty());
        when(messageRepository.countUnreadForUser(100L, 1L)).thenReturn(0L);

        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(2L);

        DirectConversationService.ConversationResult result = service.getOrCreateConversation(req, alice);

        assertThat(result.isNew()).isFalse();
        assertThat(result.dto().getId()).isEqualTo(100L);
        verify(conversationRepository, never()).save(any());
    }

    @Test
    void getOrCreateConversationCreatesNewConversation() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(bob));
        when(workspaceMembershipRepository.findByUserId(1L)).thenReturn(List.of(aliceMembership));
        when(workspaceMembershipRepository.findByUserId(2L)).thenReturn(List.of(bobMembership));
        when(conversationRepository.findExistingOneToOne(1L, 2L)).thenReturn(Optional.empty());
        when(conversationRepository.save(any())).thenReturn(conversation);
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.save(any())).thenReturn(new DirectConversationMembership());
        when(membershipRepository.findByConversationIdWithUser(100L)).thenReturn(List.of());
        when(messageRepository.findLatestMessage(eq(100L), any(Pageable.class))).thenReturn(Page.empty());
        when(messageRepository.countUnreadForUser(100L, 1L)).thenReturn(0L);

        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(2L);

        DirectConversationService.ConversationResult result = service.getOrCreateConversation(req, alice);

        assertThat(result.isNew()).isTrue();
        verify(conversationRepository, times(1)).save(any());
        verify(membershipRepository, times(2)).save(any()); // alice + bob
    }

    @Test
    void getOrCreateConversationThrowsWhenAddingSelf() {
        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(1L);

        assertThatThrownBy(() -> service.getOrCreateConversation(req, alice))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("yourself");
    }

    @Test
    void getOrCreateConversationThrowsWhenNoSharedWorkspace() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(bob));
        when(workspaceMembershipRepository.findByUserId(1L)).thenReturn(List.of(aliceMembership));
        // Bob has no workspaces — different or empty
        when(workspaceMembershipRepository.findByUserId(2L)).thenReturn(List.of());

        CreateDirectConversationRequest req = new CreateDirectConversationRequest();
        req.setParticipantId(2L);

        assertThatThrownBy(() -> service.getOrCreateConversation(req, alice))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("share a workspace");
    }

    // ----- getConversation -----

    @Test
    void getConversationSucceedsForMember() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 1L)).thenReturn(true);
        when(membershipRepository.findByConversationIdWithUser(100L)).thenReturn(List.of());
        when(messageRepository.findLatestMessage(eq(100L), any(Pageable.class))).thenReturn(Page.empty());
        when(messageRepository.countUnreadForUser(100L, 1L)).thenReturn(0L);

        DirectConversationDto result = service.getConversation(100L, alice);

        assertThat(result.getId()).isEqualTo(100L);
    }

    @Test
    void getConversationThrowsForNonMember() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 1L)).thenReturn(false);

        assertThatThrownBy(() -> service.getConversation(100L, alice))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getConversationThrowsWhenNotFound() {
        when(conversationRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getConversation(999L, alice))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ----- sendMessage -----

    @Test
    void sendMessagePersistsAndReturnsDto() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 1L)).thenReturn(true);

        DirectMessage msg = new DirectMessage();
        msg.setId(50L);
        msg.setConversation(conversation);
        msg.setSender(alice);
        msg.setContent("Hello Bob!");
        msg.setIsRead(false);
        when(messageRepository.save(any())).thenReturn(msg);

        SendDirectMessageRequest req = new SendDirectMessageRequest();
        req.setContent("Hello Bob!");

        DirectMessageDto result = service.sendMessage(100L, req, alice);

        assertThat(result.getContent()).isEqualTo("Hello Bob!");
        assertThat(result.getIsRead()).isFalse();
        verify(messageRepository, times(1)).save(any());
    }

    @Test
    void sendMessageThrowsForNonMember() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 2L)).thenReturn(false);

        SendDirectMessageRequest req = new SendDirectMessageRequest();
        req.setContent("Hello!");

        assertThatThrownBy(() -> service.sendMessage(100L, req, bob))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ----- markAsRead -----

    @Test
    void markAsReadSucceedsForRecipient() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 2L)).thenReturn(true);

        DirectMessage msg = new DirectMessage();
        msg.setId(5L);
        msg.setConversation(conversation);
        msg.setSender(alice); // alice sent it
        msg.setContent("Hi");
        msg.setIsRead(false);
        when(messageRepository.findByIdAndConversationId(5L, 100L)).thenReturn(Optional.of(msg));

        msg.setIsRead(true);
        when(messageRepository.save(any())).thenReturn(msg);

        DirectMessageDto result = service.markAsRead(100L, 5L, bob); // bob is the recipient

        assertThat(result.getIsRead()).isTrue();
    }

    @Test
    void markAsReadThrowsWhenSenderTriesToMarkOwnMessage() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 1L)).thenReturn(true);

        DirectMessage msg = new DirectMessage();
        msg.setId(5L);
        msg.setConversation(conversation);
        msg.setSender(alice);
        msg.setContent("Hi");
        msg.setIsRead(false);
        when(messageRepository.findByIdAndConversationId(5L, 100L)).thenReturn(Optional.of(msg));

        assertThatThrownBy(() -> service.markAsRead(100L, 5L, alice))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("own message");
    }

    // ----- listMessages -----

    @Test
    void listMessagesReturnsOrderedMessagesForMember() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 1L)).thenReturn(true);

        DirectMessage msg = new DirectMessage();
        msg.setId(1L);
        msg.setConversation(conversation);
        msg.setSender(alice);
        msg.setContent("Hello");
        msg.setIsRead(false);

        Page<DirectMessage> page = new PageImpl<>(List.of(msg));
        when(messageRepository.findPageByConversationId(eq(100L), any(Pageable.class))).thenReturn(page);

        List<DirectMessageDto> result = service.listMessages(100L, 0, 50, alice);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getContent()).isEqualTo("Hello");
    }

    @Test
    void listMessagesThrowsForNonMember() {
        when(conversationRepository.findById(100L)).thenReturn(Optional.of(conversation));
        when(membershipRepository.existsByConversationIdAndUserId(100L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> service.listMessages(100L, 0, 50, bob))
                .isInstanceOf(AccessDeniedException.class);
    }
}

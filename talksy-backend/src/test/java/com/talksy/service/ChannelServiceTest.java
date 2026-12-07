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
class ChannelServiceTest {

    @Mock private ChannelRepository channelRepository;
    @Mock private ChannelMembershipRepository channelMembershipRepository;
    @Mock private ChannelMessageRepository channelMessageRepository;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Mock private UserRepository userRepository;
    @Mock private ConversationInsightService conversationInsightService;

    @InjectMocks
    private ChannelService channelService;

    private User owner;
    private User member;
    private Workspace workspace;
    private Channel publicChannel;
    private Channel privateChannel;
    private WorkspaceMembership ownerMembership;
    private WorkspaceMembership regularMembership;

    @BeforeEach
    void setUp() {
        owner = new User();
        owner.setId(1L);
        owner.setEmail("alice@talksy.local");
        owner.setFullName("Alice");

        member = new User();
        member.setId(2L);
        member.setEmail("bob@talksy.local");
        member.setFullName("Bob");

        workspace = new Workspace();
        workspace.setId(10L);
        workspace.setName("Test Workspace");

        publicChannel = new Channel();
        publicChannel.setId(100L);
        publicChannel.setWorkspace(workspace);
        publicChannel.setName("general");
        publicChannel.setIsPrivate(false);
        publicChannel.setCreatedBy(owner);

        privateChannel = new Channel();
        privateChannel.setId(200L);
        privateChannel.setWorkspace(workspace);
        privateChannel.setName("secret");
        privateChannel.setIsPrivate(true);
        privateChannel.setCreatedBy(owner);

        ownerMembership = new WorkspaceMembership();
        ownerMembership.setWorkspace(workspace);
        ownerMembership.setUser(owner);
        ownerMembership.setRole("OWNER");

        regularMembership = new WorkspaceMembership();
        regularMembership.setWorkspace(workspace);
        regularMembership.setUser(member);
        regularMembership.setRole("MEMBER");
    }

    // ----- listChannels -----

    @Test
    void listChannelsReturnsAccessibleChannels() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findAccessibleChannels(10L, 1L)).thenReturn(List.of(publicChannel));

        List<ChannelDto> result = channelService.listChannels(10L, owner);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("general");
    }

    @Test
    void listChannelsThrowsAccessDeniedWhenNotMember() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> channelService.listChannels(10L, member))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ----- createChannel -----

    @Test
    void createChannelSucceedsForOwner() {
        when(workspaceMembershipRepository.findByWorkspaceIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(ownerMembership));
        when(workspaceRepository.findById(10L)).thenReturn(Optional.of(workspace));
        when(channelRepository.existsByWorkspaceIdAndName(10L, "engineering")).thenReturn(false);
        when(channelRepository.save(any())).thenReturn(publicChannel);
        when(channelMembershipRepository.save(any())).thenReturn(new ChannelMembership());

        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("Engineering");
        req.setIsPrivate(false);

        ChannelDto result = channelService.createChannel(10L, req, owner);

        assertThat(result).isNotNull();
        verify(channelRepository, times(1)).save(any());
        verify(channelMembershipRepository, times(1)).save(any());
    }

    @Test
    void createChannelThrowsForNonAdminMember() {
        when(workspaceMembershipRepository.findByWorkspaceIdAndUserId(10L, 2L))
                .thenReturn(Optional.of(regularMembership));

        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("test");

        assertThatThrownBy(() -> channelService.createChannel(10L, req, member))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("owners and admins");
    }

    @Test
    void createChannelThrowsForDuplicateName() {
        when(workspaceMembershipRepository.findByWorkspaceIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(ownerMembership));
        when(workspaceRepository.findById(10L)).thenReturn(Optional.of(workspace));
        when(channelRepository.existsByWorkspaceIdAndName(10L, "general")).thenReturn(true);

        CreateChannelRequest req = new CreateChannelRequest();
        req.setName("General");

        assertThatThrownBy(() -> channelService.createChannel(10L, req, owner))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already exists");
    }

    // ----- getChannel -----

    @Test
    void getPublicChannelSucceedsForWorkspaceMember() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);
        when(channelRepository.findById(100L)).thenReturn(Optional.of(publicChannel));

        ChannelDto result = channelService.getChannel(10L, 100L, member);

        assertThat(result.getId()).isEqualTo(100L);
    }

    @Test
    void getPrivateChannelThrowsForNonMember() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);
        when(channelRepository.findById(200L)).thenReturn(Optional.of(privateChannel));
        when(channelMembershipRepository.existsByChannelIdAndUserId(200L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> channelService.getChannel(10L, 200L, member))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("private channel");
    }

    @Test
    void getChannelThrowsWhenChannelBelongsToDifferentWorkspace() {
        Workspace other = new Workspace();
        other.setId(99L);
        publicChannel.setWorkspace(other);

        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(100L)).thenReturn(Optional.of(publicChannel));

        assertThatThrownBy(() -> channelService.getChannel(10L, 100L, owner))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ----- sendMessage -----

    @Test
    void sendMessagePersistsAndReturnsDto() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(100L)).thenReturn(Optional.of(publicChannel));

        ChannelMessage msg = new ChannelMessage();
        msg.setId(1L);
        msg.setChannel(publicChannel);
        msg.setSender(owner);
        msg.setContent("Hello!");
        when(channelMessageRepository.save(any())).thenReturn(msg);

        SendChannelMessageRequest req = new SendChannelMessageRequest();
        req.setContent("Hello!");

        ChannelMessageDto result = channelService.sendMessage(10L, 100L, req, owner);

        assertThat(result.getContent()).isEqualTo("Hello!");
        assertThat(result.getChannelId()).isEqualTo(100L);
        verify(channelMessageRepository, times(1)).save(any());
    }

    @Test
    void sendMessageThrowsForPrivateChannelNonMember() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);
        when(channelRepository.findById(200L)).thenReturn(Optional.of(privateChannel));
        when(channelMembershipRepository.existsByChannelIdAndUserId(200L, 2L)).thenReturn(false);

        SendChannelMessageRequest req = new SendChannelMessageRequest();
        req.setContent("Sneaky!");

        assertThatThrownBy(() -> channelService.sendMessage(10L, 200L, req, member))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ----- listMessages -----

    @Test
    void listMessagesReturnsOrderedMessages() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(100L)).thenReturn(Optional.of(publicChannel));

        ChannelMessage msg = new ChannelMessage();
        msg.setId(1L);
        msg.setChannel(publicChannel);
        msg.setSender(owner);
        msg.setContent("Hello");

        Page<ChannelMessage> page = new PageImpl<>(List.of(msg));
        when(channelMessageRepository.findPageByChannelId(eq(100L), any(Pageable.class))).thenReturn(page);

        List<ChannelMessageDto> result = channelService.listMessages(10L, 100L, 0, 50, owner);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getContent()).isEqualTo("Hello");
    }
}

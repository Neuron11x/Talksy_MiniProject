package com.talksy.service;

import com.talksy.dto.UserPresenceDto;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private PresenceService presenceService;

    private User alice;
    private User bob;
    private Workspace workspace1;
    private Workspace workspace2;

    @BeforeEach
    void setUp() {
        presenceService = new PresenceService(workspaceMembershipRepository, userRepository, messagingTemplate);

        alice = new User();
        alice.setId(10L);
        alice.setEmail("alice@talksy.local");
        alice.setFullName("Alice Smith");
        alice.setDisplayName("Alice");
        alice.setInitials("AS");
        alice.setAvatarColor("av-primary");
        alice.setRole("MEMBER");

        bob = new User();
        bob.setId(20L);
        bob.setEmail("bob@talksy.local");
        bob.setFullName("Bob Jones");
        bob.setDisplayName("Bob");
        bob.setInitials("BJ");
        bob.setAvatarColor("av-success");
        bob.setRole("MEMBER");

        workspace1 = new Workspace();
        workspace1.setId(100L);
        workspace1.setName("Acme Corp");

        workspace2 = new Workspace();
        workspace2.setId(200L);
        workspace2.setName("Side Project");
    }

    @Test
    void firstSessionConnectsMarksUserOnlineAndBroadcastsToWorkspaces() {
        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace1);
        m1.setUser(alice);

        WorkspaceMembership m2 = new WorkspaceMembership();
        m2.setWorkspace(workspace2);
        m2.setUser(alice);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1, m2));

        presenceService.registerSession(alice, "sess-1");

        assertThat(presenceService.isUserOnline(10L)).isTrue();

        ArgumentCaptor<UserPresenceDto> captor = ArgumentCaptor.forClass(UserPresenceDto.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/workspaces/100/presence"), captor.capture());
        verify(messagingTemplate).convertAndSend(eq("/topic/workspaces/200/presence"), captor.capture());

        List<UserPresenceDto> events = captor.getAllValues();
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getUserId()).isEqualTo(10L);
        assertThat(events.get(0).getStatus()).isEqualTo("ONLINE");
    }

    @Test
    void secondSessionForSameUserDoesNotBroadcastDuplicateOnlineEvent() {
        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace1);
        m1.setUser(alice);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1));

        presenceService.registerSession(alice, "sess-1");
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/workspaces/100/presence"), any(UserPresenceDto.class));

        // Connect tab 2
        presenceService.registerSession(alice, "sess-2");
        assertThat(presenceService.isUserOnline(10L)).isTrue();

        // No new broadcast
        verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/workspaces/100/presence"), any(UserPresenceDto.class));
    }

    @Test
    void disconnectingOneOfMultipleSessionsKeepsUserOnlineWithoutOfflineBroadcast() {
        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace1);
        m1.setUser(alice);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1));

        presenceService.registerSession(alice, "sess-1");
        presenceService.registerSession(alice, "sess-2");

        // Disconnect sess-1
        presenceService.unregisterSession("sess-1");

        assertThat(presenceService.isUserOnline(10L)).isTrue();
        // Only the initial ONLINE broadcast was made, no OFFLINE broadcast
        verify(messagingTemplate, times(1)).convertAndSend(anyString(), any(UserPresenceDto.class));
    }

    @Test
    void disconnectingLastSessionMarksUserOfflineAndBroadcasts() {
        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace1);
        m1.setUser(alice);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1));

        presenceService.registerSession(alice, "sess-1");
        reset(messagingTemplate);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1));

        // Disconnect last session
        presenceService.unregisterSession("sess-1");

        assertThat(presenceService.isUserOnline(10L)).isFalse();

        ArgumentCaptor<UserPresenceDto> captor = ArgumentCaptor.forClass(UserPresenceDto.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/workspaces/100/presence"), captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(10L);
        assertThat(captor.getValue().getStatus()).isEqualTo("OFFLINE");
    }

    @Test
    void duplicateDisconnectIsIdempotentAndSafe() {
        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(workspace1);
        m1.setUser(alice);

        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(m1));

        presenceService.registerSession(alice, "sess-1");
        presenceService.unregisterSession("sess-1");

        // Subsequent disconnect for sess-1 or unknown session
        presenceService.unregisterSession("sess-1");
        presenceService.unregisterSession("unknown-session");

        assertThat(presenceService.isUserOnline(10L)).isFalse();
    }

    @Test
    void getWorkspacePresenceThrowsAccessDeniedWhenUserNotMember() {
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(false);

        assertThatThrownBy(() -> presenceService.getWorkspacePresence(100L, alice))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("You are not a member of workspace 100");
    }

    @Test
    void getWorkspacePresenceReturnsCorrectOnlineAndOfflineMembers() {
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);

        WorkspaceMembership mAlice = new WorkspaceMembership();
        mAlice.setWorkspace(workspace1);
        mAlice.setUser(alice);
        mAlice.setRole("ADMIN");

        WorkspaceMembership mBob = new WorkspaceMembership();
        mBob.setWorkspace(workspace1);
        mBob.setUser(bob);
        mBob.setRole("MEMBER");

        when(workspaceMembershipRepository.findByWorkspaceIdWithUser(100L))
                .thenReturn(List.of(mAlice, mBob));

        // Alice is online
        when(workspaceMembershipRepository.findByUserId(10L)).thenReturn(List.of(mAlice));
        presenceService.registerSession(alice, "sess-alice");

        List<UserPresenceDto> presenceList = presenceService.getWorkspacePresence(100L, alice);

        assertThat(presenceList).hasSize(2);

        UserPresenceDto alicePresence = presenceList.stream()
                .filter(p -> p.getUserId().equals(10L))
                .findFirst()
                .orElseThrow();
        assertThat(alicePresence.getStatus()).isEqualTo("ONLINE");
        assertThat(alicePresence.getRole()).isEqualTo("ADMIN");

        UserPresenceDto bobPresence = presenceList.stream()
                .filter(p -> p.getUserId().equals(20L))
                .findFirst()
                .orElseThrow();
        assertThat(bobPresence.getStatus()).isEqualTo("OFFLINE");
        assertThat(bobPresence.getRole()).isEqualTo("MEMBER");
    }
}

package com.talksy.service;

import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkspaceServiceTest {

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @InjectMocks
    private WorkspaceService workspaceService;

    private User memberUser;
    private Workspace workspace;
    private WorkspaceMembership membership;

    @BeforeEach
    void setUp() {
        memberUser = new User();
        memberUser.setId(10L);
        memberUser.setEmail("member@talksy.local");
        memberUser.setFullName("Workspace Member");
        memberUser.setRole("MEMBER");

        workspace = new Workspace();
        workspace.setId(1L);
        workspace.setName("Acme");

        membership = new WorkspaceMembership();
        membership.setId(100L);
        membership.setWorkspace(workspace);
        membership.setUser(memberUser);
        membership.setRole("MEMBER");
    }

    @Test
    void getWorkspaceMembersReturnsSafeDtosWhenAuthorized() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(workspaceMembershipRepository.findByWorkspaceIdWithUser(1L)).thenReturn(List.of(membership));

        List<UserSummaryDto> members = workspaceService.getWorkspaceMembers(1L, memberUser);

        assertEquals(1, members.size());
        assertEquals(10L, members.get(0).getId());
        assertEquals("member@talksy.local", members.get(0).getEmail());
        assertEquals("Workspace Member", members.get(0).getFullName());
        assertEquals("MEMBER", members.get(0).getRole());
    }

    @Test
    void getWorkspaceMembersThrowsAccessDeniedWhenUserNotInWorkspace() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () ->
                workspaceService.getWorkspaceMembers(1L, memberUser));
    }

    @Test
    void getWorkspaceMembersThrowsNotFoundWhenWorkspaceMissing() {
        when(workspaceRepository.existsById(999L)).thenReturn(false);

        assertThrows(ResourceNotFoundException.class, () ->
                workspaceService.getWorkspaceMembers(999L, memberUser));
    }

    @Test
    void selectWorkspaceSucceedsWhenUserIsMemberAndSetsRole() {
        workspace.setSlug("acme");
        when(workspaceRepository.findById(1L)).thenReturn(Optional.of(workspace));
        when(workspaceMembershipRepository.findByWorkspaceIdAndUserId(1L, 10L)).thenReturn(Optional.of(membership));
        when(workspaceMembershipRepository.findByUserIdWithWorkspace(10L)).thenReturn(List.of(membership));

        var dto = workspaceService.selectWorkspace(1L, memberUser);

        assertNotNull(dto.getWorkspace());
        assertEquals(1L, dto.getWorkspace().getId());
        assertEquals("Acme", dto.getWorkspace().getName());
        assertEquals("MEMBER", dto.getRole());
        assertEquals(1, dto.getWorkspaces().size());
    }

    @Test
    void selectWorkspaceThrowsAccessDeniedWhenMembershipMissing() {
        Workspace unauthorizedWs = new Workspace();
        unauthorizedWs.setId(2L);
        unauthorizedWs.setName("Secret Org");

        when(workspaceRepository.findById(2L)).thenReturn(Optional.of(unauthorizedWs));
        when(workspaceMembershipRepository.findByWorkspaceIdAndUserId(2L, 10L)).thenReturn(Optional.empty());

        assertThrows(AccessDeniedException.class, () ->
                workspaceService.selectWorkspace(2L, memberUser));
    }
}

package com.talksy.controller;

import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.PresenceService;
import com.talksy.service.WorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(WorkspaceController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class WorkspaceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkspaceService workspaceService;

    @MockitoBean
    private PresenceService presenceService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    private User testUser;
    private UserSummaryDto memberDto;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("alex@talksy.local");
        testUser.setFullName("Alex Chen");

        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        memberDto = new UserSummaryDto(1L, "alex@talksy.local", "Alex Chen", "Alex", "AC", "av-primary", "OWNER");
    }

    @Test
    void getMembersReturns200WithMemberListWhenAuthorized() throws Exception {
        when(workspaceService.getWorkspaceMembers(eq(1L), eq(testUser)))
                .thenReturn(List.of(memberDto));

        mockMvc.perform(get("/api/workspaces/1/members")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].email").value("alex@talksy.local"))
                .andExpect(jsonPath("$[0].fullName").value("Alex Chen"));
    }

    @Test
    void getMembersReturns403WhenUserIsNotWorkspaceMember() throws Exception {
        when(workspaceService.getWorkspaceMembers(eq(2L), eq(testUser)))
                .thenThrow(new AccessDeniedException("Access denied: you are not a member of workspace id 2"));

        mockMvc.perform(get("/api/workspaces/2/members")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    void getMembersReturns404WhenWorkspaceDoesNotExist() throws Exception {
        when(workspaceService.getWorkspaceMembers(eq(999L), eq(testUser)))
                .thenThrow(new ResourceNotFoundException("Workspace", "id", 999L));

        mockMvc.perform(get("/api/workspaces/999/members")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/workspaces/1/members"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getPresenceReturns200WithPresenceListWhenAuthorized() throws Exception {
        com.talksy.dto.UserPresenceDto presenceDto = new com.talksy.dto.UserPresenceDto(
                1L, "alex@talksy.local", "Alex Chen", "Alex", "AC", "av-primary", "OWNER", "ONLINE", java.time.Instant.now());
        when(presenceService.getWorkspacePresence(eq(1L), eq(testUser)))
                .thenReturn(List.of(presenceDto));

        mockMvc.perform(get("/api/workspaces/1/presence")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(1))
                .andExpect(jsonPath("$[0].status").value("ONLINE"));
    }

    @Test
    void getPresenceReturns403WhenUserIsNotWorkspaceMember() throws Exception {
        when(presenceService.getWorkspacePresence(eq(2L), eq(testUser)))
                .thenThrow(new AccessDeniedException("Access denied: you are not a member of workspace id 2"));

        mockMvc.perform(get("/api/workspaces/2/presence")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void listMyWorkspacesReturnsAuthorizedList() throws Exception {
        com.talksy.dto.UserDto.WorkspaceSummary ws = new com.talksy.dto.UserDto.WorkspaceSummary();
        ws.setId(1L);
        ws.setName("Acme");
        ws.setSlug("acme");
        ws.setRole("OWNER");
        when(workspaceService.listUserWorkspaces(eq(testUser))).thenReturn(List.of(ws));

        mockMvc.perform(get("/api/workspaces")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("Acme"));
    }

    @Test
    void selectWorkspaceReturns403WhenUnauthorized() throws Exception {
        when(workspaceService.selectWorkspace(eq(99L), eq(testUser)))
                .thenThrow(new AccessDeniedException("Access denied"));

        mockMvc.perform(post("/api/workspaces/99/select")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isForbidden());
    }
}

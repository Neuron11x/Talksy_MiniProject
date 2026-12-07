package com.talksy.service;

import com.talksy.dto.LoginRequest;
import com.talksy.dto.RegisterRequest;
import com.talksy.dto.UserDto;
import com.talksy.entity.RefreshToken;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.security.JwtService;
import com.talksy.security.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenService refreshTokenService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                userRepository,
                workspaceRepository,
                workspaceMembershipRepository,
                passwordEncoder,
                jwtService,
                refreshTokenService
        );
    }

    @Test
    void registerCreatesUserWorkspaceAndIssuesTokens() {
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Alex Chen");
        req.setEmail("alex@example.com");
        req.setPassword("ValidPassword123!");
        req.setWorkspaceName("Acme Corp");
        req.setWorkspaceSlug("acme-corp");

        when(userRepository.existsByEmail("alex@example.com")).thenReturn(false);
        when(workspaceRepository.existsBySlug("acme-corp")).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$hashedPassword");

        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(10L);
            return u;
        });

        when(workspaceRepository.save(any(Workspace.class))).thenAnswer(invocation -> {
            Workspace ws = invocation.getArgument(0);
            ws.setId(20L);
            return ws;
        });

        when(jwtService.generateAccessToken(any(User.class))).thenReturn("mock-jwt-token");
        when(jwtService.getAccessTokenExpirySeconds()).thenReturn(900L);

        RefreshToken dummyRt = new RefreshToken();
        dummyRt.setId(30L);
        when(refreshTokenService.createRefreshToken(any(User.class)))
                .thenReturn(new RefreshTokenService.RotationResult("mock-raw-refresh", dummyRt));

        AuthService.AuthResult result = authService.register(req);

        assertNotNull(result);
        assertEquals("mock-jwt-token", result.response().getAccessToken());
        assertEquals("mock-raw-refresh", result.rawRefreshToken());
        assertEquals("alex@example.com", result.response().getUser().getEmail());
        assertEquals("AC", result.response().getUser().getInitials());
        assertEquals("OWNER", result.response().getUser().getRole());
        assertEquals("Acme Corp", result.response().getUser().getWorkspace().getName());
        assertEquals("acme-corp", result.response().getUser().getWorkspace().getSlug());

        verify(userRepository).save(any(User.class));
        verify(workspaceRepository).save(any(Workspace.class));
        verify(workspaceMembershipRepository).save(any(WorkspaceMembership.class));
    }

    @Test
    void registerFailsWhenEmailAlreadyExists() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("existing@example.com");
        req.setPassword("Password123!");
        req.setFullName("Existing User");
        req.setWorkspaceSlug("existing-ws");

        when(userRepository.existsByEmail("existing@example.com")).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                authService.register(req)
        );

        assertTrue(ex.getMessage().contains("already exists"));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void registerFailsWhenWorkspaceSlugAlreadyExists() {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("new@example.com");
        req.setPassword("Password123!");
        req.setFullName("New User");
        req.setWorkspaceName("Taken Workspace");
        req.setWorkspaceSlug("taken-slug");

        when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(workspaceRepository.existsBySlug("taken-slug")).thenReturn(true);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                authService.register(req)
        );

        assertTrue(ex.getMessage().contains("already taken"));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void loginSucceedsWithValidCredentials() {
        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("CorrectPassword123!");

        User user = new User();
        user.setId(1L);
        user.setEmail("alex@example.com");
        user.setFullName("Alex Chen");
        user.setPasswordHash("$2a$10$hashed");
        user.setRole("MEMBER");

        Workspace ws = new Workspace();
        ws.setId(5L);
        ws.setName("Acme Corp");
        ws.setSlug("acme-corp");

        WorkspaceMembership wm = new WorkspaceMembership();
        wm.setWorkspace(ws);
        wm.setUser(user);

        when(userRepository.findByEmail("alex@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("CorrectPassword123!", "$2a$10$hashed")).thenReturn(true);
        when(workspaceMembershipRepository.findByUserId(1L)).thenReturn(List.of(wm));
        when(jwtService.generateAccessToken(user)).thenReturn("mock-jwt");
        when(jwtService.getAccessTokenExpirySeconds()).thenReturn(900L);

        RefreshToken dummyRt = new RefreshToken();
        when(refreshTokenService.createRefreshToken(user))
                .thenReturn(new RefreshTokenService.RotationResult("mock-refresh", dummyRt));

        AuthService.AuthResult result = authService.login(req);

        assertNotNull(result);
        assertEquals("mock-jwt", result.response().getAccessToken());
        assertEquals("mock-refresh", result.rawRefreshToken());
        assertEquals("ONLINE", user.getStatus());
    }

    @Test
    void loginFailsWithWrongPassword() {
        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("WrongPassword!");

        User user = new User();
        user.setEmail("alex@example.com");
        user.setPasswordHash("$2a$10$hashed");

        when(userRepository.findByEmail("alex@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("WrongPassword!", "$2a$10$hashed")).thenReturn(false);

        assertThrows(BadCredentialsException.class, () -> authService.login(req));
    }

    @Test
    void loginReturnsAllAuthorizedWorkspacesForMultiWorkspaceUser() {
        LoginRequest req = new LoginRequest();
        req.setEmail("multi@example.com");
        req.setPassword("CorrectPassword123!");

        User user = new User();
        user.setId(7L);
        user.setEmail("multi@example.com");
        user.setFullName("Multi User");
        user.setPasswordHash("$2a$10$hashed");
        user.setRole("MEMBER");

        Workspace ws1 = new Workspace();
        ws1.setId(10L);
        ws1.setName("Alpha Org");
        ws1.setSlug("alpha-org");

        Workspace ws2 = new Workspace();
        ws2.setId(20L);
        ws2.setName("Beta Team");
        ws2.setSlug("beta-team");

        WorkspaceMembership m1 = new WorkspaceMembership();
        m1.setWorkspace(ws1);
        m1.setUser(user);
        m1.setRole("OWNER");

        WorkspaceMembership m2 = new WorkspaceMembership();
        m2.setWorkspace(ws2);
        m2.setUser(user);
        m2.setRole("MEMBER");

        when(userRepository.findByEmail("multi@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("CorrectPassword123!", "$2a$10$hashed")).thenReturn(true);
        when(workspaceMembershipRepository.findByUserId(7L)).thenReturn(List.of(m1, m2));
        when(jwtService.generateAccessToken(user)).thenReturn("mock-jwt");
        when(jwtService.getAccessTokenExpirySeconds()).thenReturn(900L);
        RefreshToken dummyRt = new RefreshToken();
        when(refreshTokenService.createRefreshToken(user))
                .thenReturn(new RefreshTokenService.RotationResult("mock-refresh", dummyRt));

        AuthService.AuthResult result = authService.login(req);

        assertNotNull(result.response().getUser().getWorkspace());
        assertEquals(10L, result.response().getUser().getWorkspace().getId());
        assertEquals("OWNER", result.response().getUser().getRole());
        assertEquals(2, result.response().getUser().getWorkspaces().size());
    }

    @Test
    void loginHandlesUserWithNoWorkspacesSafely() {
        LoginRequest req = new LoginRequest();
        req.setEmail("noworkspace@example.com");
        req.setPassword("CorrectPassword123!");

        User user = new User();
        user.setId(8L);
        user.setEmail("noworkspace@example.com");
        user.setFullName("Solo User");
        user.setPasswordHash("$2a$10$hashed");
        user.setRole("MEMBER");

        when(userRepository.findByEmail("noworkspace@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("CorrectPassword123!", "$2a$10$hashed")).thenReturn(true);
        when(workspaceMembershipRepository.findByUserId(8L)).thenReturn(List.of());
        when(jwtService.generateAccessToken(user)).thenReturn("mock-jwt");
        when(jwtService.getAccessTokenExpirySeconds()).thenReturn(900L);
        RefreshToken dummyRt = new RefreshToken();
        when(refreshTokenService.createRefreshToken(user))
                .thenReturn(new RefreshTokenService.RotationResult("mock-refresh", dummyRt));

        AuthService.AuthResult result = authService.login(req);

        assertNull(result.response().getUser().getWorkspace());
        assertTrue(result.response().getUser().getWorkspaces().isEmpty());
    }
}

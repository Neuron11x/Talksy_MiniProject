package com.talksy.security;

import com.talksy.dto.AuthResponse;
import com.talksy.dto.LoginRequest;
import com.talksy.dto.RegisterRequest;
import com.talksy.dto.UserDto;
import com.talksy.entity.RefreshToken;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.repository.RefreshTokenRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * End-to-end unit verification of the complete authentication lifecycle:
 * Registration -> Login -> Token Refresh Rotation -> Replay Attack Defense -> Logout.
 */
@ExtendWith(MockitoExtension.class)
class AuthLifecycleVerificationTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private RefreshTokenService refreshTokenService;
    private AuthService authService;

    // Simulated in-memory storage for repository mocks
    private final Map<String, RefreshToken> tokenDb = new HashMap<>();

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();

        jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secret", "dGVzdC1vbmx5LXNlY3JldC10aGlzLWlzLTY0LWJ5dGVzLWxvbmctZm9yLXRlc3RpbmctcHVycG9zZXMtb25seQ==");
        ReflectionTestUtils.setField(jwtService, "accessTokenExpirySeconds", 900L);
        ReflectionTestUtils.setField(jwtService, "issuer", "talksy-backend");
        jwtService.init();

        refreshTokenService = new RefreshTokenService(refreshTokenRepository);
        ReflectionTestUtils.setField(refreshTokenService, "expiryDays", 7);

        authService = new AuthService(
                userRepository,
                workspaceRepository,
                workspaceMembershipRepository,
                passwordEncoder,
                jwtService,
                refreshTokenService
        );

        tokenDb.clear();

        lenient().when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> {
            RefreshToken rt = invocation.getArgument(0);
            tokenDb.put(rt.getTokenHash(), rt);
            return rt;
        });

        lenient().when(refreshTokenRepository.findByTokenHash(anyString())).thenAnswer(invocation -> {
            String hash = invocation.getArgument(0);
            return Optional.ofNullable(tokenDb.get(hash));
        });

        lenient().doAnswer(invocation -> {
            String familyId = invocation.getArgument(0);
            tokenDb.values().stream()
                    .filter(t -> familyId.equals(t.getFamilyId()))
                    .forEach(t -> t.setRevoked(true));
            return null;
        }).when(refreshTokenRepository).revokeAllByFamilyId(anyString());
    }

    @Test
    void completeAuthenticationLifecycleSucceedsWithReplayDefense() {
        // ── 1. REGISTRATION ──────────────────────────────────────────────────────────
        RegisterRequest regReq = new RegisterRequest();
        regReq.setFullName("Priya Patel");
        regReq.setEmail("priya@example.com");
        regReq.setPassword("PriyaSecurePass123!");
        regReq.setWorkspaceName("TechCorp");
        regReq.setWorkspaceSlug("techcorp");

        when(userRepository.existsByEmail("priya@example.com")).thenReturn(false);
        when(workspaceRepository.existsBySlug("techcorp")).thenReturn(false);

        User savedUser = new User();
        savedUser.setId(101L);
        savedUser.setEmail("priya@example.com");
        savedUser.setFullName("Priya Patel");
        savedUser.setDisplayName("Priya Patel");
        savedUser.setInitials("PP");
        savedUser.setPasswordHash(passwordEncoder.encode(regReq.getPassword()));
        savedUser.setRole("OWNER");
        savedUser.setStatus("ONLINE");

        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        Workspace savedWorkspace = new Workspace();
        savedWorkspace.setId(201L);
        savedWorkspace.setName("TechCorp");
        savedWorkspace.setSlug("techcorp");
        savedWorkspace.setOwner(savedUser);

        when(workspaceRepository.save(any(Workspace.class))).thenReturn(savedWorkspace);

        AuthService.AuthResult regResult = authService.register(regReq);

        assertNotNull(regResult);
        assertNotNull(regResult.response().getAccessToken(), "Access token must be generated");
        assertEquals("Bearer", regResult.response().getTokenType());
        assertEquals("priya@example.com", regResult.response().getUser().getEmail());
        assertEquals("PP", regResult.response().getUser().getInitials());
        assertEquals("TechCorp", regResult.response().getUser().getWorkspace().getName());
        assertNotNull(regResult.rawRefreshToken(), "Initial raw refresh token must be issued");

        String initialRawToken = regResult.rawRefreshToken();

        // ── 2. LOGIN ─────────────────────────────────────────────────────────────────
        LoginRequest loginReq = new LoginRequest();
        loginReq.setEmail("priya@example.com");
        loginReq.setPassword("PriyaSecurePass123!");

        when(userRepository.findByEmail("priya@example.com")).thenReturn(Optional.of(savedUser));
        WorkspaceMembership wm = new WorkspaceMembership();
        wm.setWorkspace(savedWorkspace);
        wm.setUser(savedUser);
        when(workspaceMembershipRepository.findByUserId(101L)).thenReturn(List.of(wm));

        AuthService.AuthResult loginResult = authService.login(loginReq);
        assertNotNull(loginResult.response().getAccessToken());
        assertNotNull(loginResult.rawRefreshToken());

        String loginRawRefreshToken = loginResult.rawRefreshToken();

        // ── 3. TOKEN ROTATION (REFRESH) ──────────────────────────────────────────────
        AuthService.AuthResult refreshResult = authService.refresh(loginRawRefreshToken);
        assertNotNull(refreshResult.response().getAccessToken());
        assertNotNull(refreshResult.rawRefreshToken());
        assertNotEquals(loginRawRefreshToken, refreshResult.rawRefreshToken(), "Rotated token must differ from old token");

        String secondGenerationRawToken = refreshResult.rawRefreshToken();

        // ── 4. REPLAY ATTACK DETECTION ──────────────────────────────────────────────
        // Attempting to reuse loginRawRefreshToken (which has already been rotated)
        BadCredentialsException replayEx = assertThrows(BadCredentialsException.class, () ->
                authService.refresh(loginRawRefreshToken)
        );
        assertTrue(replayEx.getMessage().contains("reuse detected"),
                "Replaying consumed token must trigger reuse detection");

        // After replay detection, all tokens in that family must be revoked
        verify(refreshTokenRepository, atLeastOnce()).revokeAllByFamilyId(anyString());

        // Attempting to use the subsequent token also fails because its entire family was revoked
        assertThrows(BadCredentialsException.class, () ->
                authService.refresh(secondGenerationRawToken)
        );

        // ── 5. CURRENT USER LOOKUP ──────────────────────────────────────────────────
        UserDto currentUser = authService.getCurrentUser("priya@example.com");
        assertNotNull(currentUser);
        assertEquals("Priya Patel", currentUser.getFullName());
        assertEquals("techcorp", currentUser.getWorkspace().getSlug());

        // ── 6. LOGOUT ────────────────────────────────────────────────────────────────
        authService.logout(initialRawToken);
        verify(refreshTokenRepository, atLeastOnce()).findByTokenHash(anyString());
    }
}

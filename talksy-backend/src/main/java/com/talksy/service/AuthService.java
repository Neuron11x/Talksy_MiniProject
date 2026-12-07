package com.talksy.service;

import com.talksy.dto.AuthResponse;
import com.talksy.dto.LoginRequest;
import com.talksy.dto.RegisterRequest;
import com.talksy.dto.UserDto;
import com.talksy.dto.WorkspaceInvitationDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import com.talksy.security.JwtService;
import com.talksy.security.RefreshTokenService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class AuthService {

    private static final String[] AVATAR_COLORS = {
            "#4361EE", "#3A0CA3", "#7209B7", "#F72585", "#4CC9F0",
            "#06D6A0", "#118AB2", "#073B4C", "#FFD166", "#EF476F"
    };

    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final WorkspaceInvitationRepository workspaceInvitationRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(UserRepository userRepository,
                       WorkspaceRepository workspaceRepository,
                       WorkspaceMembershipRepository workspaceMembershipRepository,
                       WorkspaceInvitationRepository workspaceInvitationRepository,
                       ChannelRepository channelRepository,
                       ChannelMembershipRepository channelMembershipRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.workspaceInvitationRepository = workspaceInvitationRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    /**
     * Backward-compatible constructor for unit test suites.
     */
    public AuthService(UserRepository userRepository,
                       WorkspaceRepository workspaceRepository,
                       WorkspaceMembershipRepository workspaceMembershipRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService) {
        this(userRepository, workspaceRepository, workspaceMembershipRepository, null, null, null, passwordEncoder, jwtService, refreshTokenService);
    }

    public record AuthResult(AuthResponse response, String rawRefreshToken) {}

    /**
     * Registers a new user. Supports both:
     * 1. Registering via workspace invitation (joining existing workspace).
     * 2. Registering as a new workspace owner (creating a new workspace).
     */
    @Transactional
    public AuthResult register(RegisterRequest request) {
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("An account with this email address already exists");
        }

        // Case A: Registering via invitation code
        if (request.getInviteCode() != null && !request.getInviteCode().isBlank()) {
            String code = request.getInviteCode().trim();
            WorkspaceInvitation invitation = workspaceInvitationRepository.findByInvitationCodeWithWorkspace(code)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid invitation code: " + code));

            if (!invitation.isValid()) {
                throw new IllegalArgumentException("This invitation code has expired or reached its maximum usage limit");
            }

            Workspace workspace = invitation.getWorkspace();
            String role = invitation.getRole() != null ? invitation.getRole() : "MEMBER";

            // 1. Create and persist User
            User user = new User();
            user.setEmail(email);
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
            user.setFullName(request.getFullName().trim());
            user.setDisplayName(request.getFullName().trim());
            user.setInitials(extractInitials(request.getFullName()));
            user.setAvatarColor(pickAvatarColor(email));
            user.setRole(role);
            user.setStatus("ONLINE");
            User savedUser = userRepository.save(user);

            // 2. Add to WorkspaceMembership
            WorkspaceMembership membership = new WorkspaceMembership();
            membership.setWorkspace(workspace);
            membership.setUser(savedUser);
            membership.setRole(role);
            workspaceMembershipRepository.save(membership);

            // 3. Add to public channels in this workspace
            List<Channel> publicChannels = channelRepository.findByWorkspaceIdAndIsPrivateFalse(workspace.getId());
            for (Channel ch : publicChannels) {
                if (!channelMembershipRepository.existsByChannelIdAndUserId(ch.getId(), savedUser.getId())) {
                    ChannelMembership cm = new ChannelMembership();
                    cm.setChannel(ch);
                    cm.setUser(savedUser);
                    cm.setRole("MEMBER");
                    channelMembershipRepository.save(cm);
                }
            }

            // 4. Increment invitation usage
            invitation.setUsesCount(invitation.getUsesCount() + 1);
            workspaceInvitationRepository.save(invitation);

            // 5. Generate tokens
            String accessToken = jwtService.generateAccessToken(savedUser);
            RefreshTokenService.RotationResult rtResult = refreshTokenService.createRefreshToken(savedUser);

            AuthResponse response = new AuthResponse();
            response.setAccessToken(accessToken);
            response.setTokenType("Bearer");
            response.setExpiresIn(jwtService.getAccessTokenExpirySeconds());
            response.setUser(toUserDto(savedUser, workspace, List.of(membership)));

            return new AuthResult(response, rtResult.rawToken());
        }

        // Case B: Creating a brand new workspace
        String rawSlug = request.getWorkspaceSlug() != null && !request.getWorkspaceSlug().isBlank()
                ? request.getWorkspaceSlug()
                : request.getWorkspaceUrl();

        if (rawSlug == null || rawSlug.isBlank()) {
            throw new IllegalArgumentException("Workspace URL slug is required");
        }
        if (request.getWorkspaceName() == null || request.getWorkspaceName().isBlank()) {
            throw new IllegalArgumentException("Workspace name is required");
        }

        String slug = sanitizeSlug(rawSlug);
        if (workspaceRepository.existsBySlug(slug)) {
            throw new IllegalArgumentException("A workspace with the URL '" + slug + "' is already taken");
        }

        // 1. Create and persist User
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setFullName(request.getFullName().trim());
        user.setDisplayName(request.getFullName().trim());
        user.setInitials(extractInitials(request.getFullName()));
        user.setAvatarColor(pickAvatarColor(email));
        user.setRole("OWNER");
        user.setStatus("ONLINE");
        User savedUser = userRepository.save(user);

        // 2. Create and persist Workspace
        Workspace workspace = new Workspace();
        workspace.setName(request.getWorkspaceName().trim());
        workspace.setSlug(slug);
        workspace.setOwner(savedUser);
        Workspace savedWorkspace = workspaceRepository.save(workspace);

        // 3. Create and persist WorkspaceMembership
        WorkspaceMembership membership = new WorkspaceMembership();
        membership.setWorkspace(savedWorkspace);
        membership.setUser(savedUser);
        membership.setRole("OWNER");
        workspaceMembershipRepository.save(membership);

        // 4. Create default general channel
        if (channelRepository != null && channelMembershipRepository != null) {
            Channel general = new Channel();
            general.setWorkspace(savedWorkspace);
            general.setName("general");
            general.setTopic("General workspace discussion");
            general.setIsPrivate(false);
            general.setCreatedBy(savedUser);
            Channel savedGeneral = channelRepository.save(general);

            ChannelMembership generalCm = new ChannelMembership();
            generalCm.setChannel(savedGeneral);
            generalCm.setUser(savedUser);
            generalCm.setRole("ADMIN");
            channelMembershipRepository.save(generalCm);
        }

        // 5. Generate Access Token & Refresh Token
        String accessToken = jwtService.generateAccessToken(savedUser);
        RefreshTokenService.RotationResult rtResult = refreshTokenService.createRefreshToken(savedUser);

        // 6. Build AuthResponse
        AuthResponse response = new AuthResponse();
        response.setAccessToken(accessToken);
        response.setTokenType("Bearer");
        response.setExpiresIn(jwtService.getAccessTokenExpirySeconds());
        response.setUser(toUserDto(savedUser, savedWorkspace, List.of(membership)));

        return new AuthResult(response, rtResult.rawToken());
    }

    /**
     * Validates and retrieves an invitation code for prospective users.
     */
    @Transactional(readOnly = true)
    public WorkspaceInvitationDto getInvitation(String code) {
        WorkspaceInvitation inv = workspaceInvitationRepository.findByInvitationCodeWithWorkspace(code.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Invitation", "code", code));

        if (!inv.isValid()) {
            throw new IllegalArgumentException("This invitation has expired or reached its maximum usage limit");
        }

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

    /**
     * Authenticates an existing user and issues tokens.
     */
    @Transactional
    public AuthResult login(LoginRequest request) {
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid email or password");
        }

        // Update status to ONLINE on successful login
        user.setStatus("ONLINE");
        userRepository.save(user);

        // Find authorized workspace memberships
        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByUserId(user.getId());
        Workspace workspace = memberships != null && !memberships.isEmpty() ? memberships.get(0).getWorkspace() : null;

        // Generate tokens
        String accessToken = jwtService.generateAccessToken(user);
        RefreshTokenService.RotationResult rtResult = refreshTokenService.createRefreshToken(user);

        AuthResponse response = new AuthResponse();
        response.setAccessToken(accessToken);
        response.setTokenType("Bearer");
        response.setExpiresIn(jwtService.getAccessTokenExpirySeconds());
        response.setUser(toUserDto(user, workspace, memberships));

        return new AuthResult(response, rtResult.rawToken());
    }

    /**
     * Rotates a valid refresh token and issues a new access token + refresh token.
     */
    @Transactional
    public AuthResult refresh(String rawRefreshToken) {
        RefreshTokenService.RotationResult rtResult = refreshTokenService.rotateRefreshToken(rawRefreshToken);
        User user = rtResult.refreshToken().getUser();

        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByUserId(user.getId());
        Workspace workspace = memberships != null && !memberships.isEmpty() ? memberships.get(0).getWorkspace() : null;
        String accessToken = jwtService.generateAccessToken(user);

        AuthResponse response = new AuthResponse();
        response.setAccessToken(accessToken);
        response.setTokenType("Bearer");
        response.setExpiresIn(jwtService.getAccessTokenExpirySeconds());
        response.setUser(toUserDto(user, workspace, memberships));

        return new AuthResult(response, rtResult.rawToken());
    }

    /**
     * Logs out the user by revoking their refresh token.
     */
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeToken(rawRefreshToken);
    }

    /**
     * Retrieves current user profile by email with their workspace details.
     */
    @Transactional(readOnly = true)
    public UserDto getCurrentUser(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found with email: " + email));

        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByUserId(user.getId());
        Workspace workspace = memberships != null && !memberships.isEmpty() ? memberships.get(0).getWorkspace() : null;
        return toUserDto(user, workspace, memberships);
    }

    public UserDto toUserDto(User user, Workspace workspace) {
        return toUserDto(user, workspace, null);
    }

    public UserDto toUserDto(User user, Workspace workspace, List<WorkspaceMembership> memberships) {
        UserDto dto = new UserDto();
        dto.setId(user.getId());
        dto.setEmail(user.getEmail());
        dto.setFullName(user.getFullName());
        dto.setDisplayName(user.getDisplayName());
        dto.setBio(user.getBio());
        dto.setInitials(user.getInitials());
        dto.setAvatarColor(user.getAvatarColor());
        dto.setAvatarUrl(user.getAvatarUrl());
        dto.setRole(user.getRole());
        dto.setStatus(user.getStatus());

        java.util.Map<Long, UserDto.WorkspaceSummary> summaryMap = new java.util.LinkedHashMap<>();
        if (memberships != null) {
            for (WorkspaceMembership wm : memberships) {
                if (wm == null || wm.getWorkspace() == null) continue;
                Workspace w = wm.getWorkspace();
                if (w.getId() != null && !summaryMap.containsKey(w.getId())) {
                    UserDto.WorkspaceSummary summary = new UserDto.WorkspaceSummary();
                    summary.setId(w.getId());
                    summary.setName(w.getName());
                    summary.setSlug(w.getSlug());
                    summary.setRole(wm.getRole() != null ? wm.getRole() : user.getRole());
                    summaryMap.put(w.getId(), summary);
                }
            }
        }

        if (workspace != null) {
            UserDto.WorkspaceSummary activeWs = workspace.getId() != null ? summaryMap.get(workspace.getId()) : null;
            if (activeWs == null) {
                activeWs = new UserDto.WorkspaceSummary();
                activeWs.setId(workspace.getId());
                activeWs.setName(workspace.getName());
                activeWs.setSlug(workspace.getSlug());
                activeWs.setRole(user.getRole());
                if (workspace.getId() != null) {
                    summaryMap.put(workspace.getId(), activeWs);
                }
            }
            dto.setWorkspace(activeWs);
            if (activeWs.getRole() != null && !activeWs.getRole().isBlank()) {
                dto.setRole(activeWs.getRole());
            }
        }

        dto.setWorkspaces(new java.util.ArrayList<>(summaryMap.values()));
        return dto;
    }

    private String extractInitials(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "U";
        }
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        String first = parts[0].substring(0, 1);
        String last = parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase(Locale.ROOT);
    }

    private String pickAvatarColor(String email) {
        int hash = Math.abs(email.hashCode());
        return AVATAR_COLORS[hash % AVATAR_COLORS.length];
    }

    private String sanitizeSlug(String raw) {
        String slug = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-+", "-");
        if (slug.startsWith("-")) slug = slug.substring(1);
        if (slug.endsWith("-")) slug = slug.substring(0, slug.length() - 1);
        return slug.isEmpty() ? "workspace" : slug;
    }
}

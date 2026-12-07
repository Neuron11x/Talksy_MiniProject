package com.talksy.controller;

import com.talksy.dto.UpdatePreferencesRequest;
import com.talksy.dto.UpdateProfileRequest;
import com.talksy.dto.UserDto;
import com.talksy.dto.UserPreferenceDto;
import com.talksy.entity.User;
import com.talksy.entity.UserPreference;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.UserPreferenceRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.AuthService;
import com.talksy.service.MediaStorageService;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final CurrentUserResolver currentUserResolver;
    private final AuthService authService;
    private final MediaStorageService mediaStorageService;
    private final UserPreferenceRepository userPreferenceRepository;

    public UserController(UserRepository userRepository,
                          WorkspaceMembershipRepository workspaceMembershipRepository,
                          CurrentUserResolver currentUserResolver,
                          AuthService authService,
                          MediaStorageService mediaStorageService,
                          UserPreferenceRepository userPreferenceRepository) {
        this.userRepository = userRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.currentUserResolver = currentUserResolver;
        this.authService = authService;
        this.mediaStorageService = mediaStorageService;
        this.userPreferenceRepository = userPreferenceRepository;
    }

    /**
     * Get current user profile.
     */
    @GetMapping("/profile")
    public ResponseEntity<UserDto> getProfile(@AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        Workspace workspace = findPrimaryWorkspace(currentUser.getId());
        return ResponseEntity.ok(authService.toUserDto(currentUser, workspace));
    }

    /**
     * Update current user profile (display name, full name, bio).
     */
    @PutMapping("/profile")
    @Transactional
    public ResponseEntity<UserDto> updateProfile(
            @Valid @RequestBody UpdateProfileRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        if (request.getDisplayName() != null) {
            currentUser.setDisplayName(request.getDisplayName().trim());
        }
        if (request.getFullName() != null && !request.getFullName().isBlank()) {
            currentUser.setFullName(request.getFullName().trim());
        }
        if (request.getBio() != null) {
            currentUser.setBio(request.getBio().trim());
        }

        User saved = userRepository.save(currentUser);
        Workspace workspace = findPrimaryWorkspace(saved.getId());
        return ResponseEntity.ok(authService.toUserDto(saved, workspace));
    }

    /**
     * Upload or replace profile avatar picture.
     */
    @PostMapping(value = "/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<UserDto> uploadAvatar(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        MediaStorageService.StoredAttachmentInfo info = mediaStorageService.storeAvatar(currentUser.getId(), file);

        currentUser.setAvatarUrl(info.downloadUrl());
        User saved = userRepository.save(currentUser);
        Workspace workspace = findPrimaryWorkspace(saved.getId());
        return ResponseEntity.ok(authService.toUserDto(saved, workspace));
    }

    /**
     * Remove current user profile avatar picture.
     */
    @DeleteMapping("/profile/avatar")
    @Transactional
    public ResponseEntity<UserDto> removeAvatar(@AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        currentUser.setAvatarUrl(null);
        User saved = userRepository.save(currentUser);
        Workspace workspace = findPrimaryWorkspace(saved.getId());
        return ResponseEntity.ok(authService.toUserDto(saved, workspace));
    }

    /**
     * Serve profile avatar image.
     */
    @GetMapping("/{userId}/avatar")
    public ResponseEntity<Resource> getAvatar(@PathVariable Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));

        // Locate avatar file on disk
        Path avatarDir = Paths.get("./media_storage/avatars/user_" + userId).toAbsolutePath().normalize();
        if (!Files.exists(avatarDir) || !Files.isDirectory(avatarDir)) {
            return ResponseEntity.notFound().build();
        }

        try {
            List<Path> files;
            try (var stream = Files.list(avatarDir)) {
                files = stream.filter(Files::isRegularFile).sorted((a, b) -> {
                    try {
                        return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                    } catch (IOException e) {
                        return 0;
                    }
                }).toList();
            }

            if (files.isEmpty()) {
                return ResponseEntity.notFound().build();
            }

            Path latestAvatar = files.get(0);
            String probeType = Files.probeContentType(latestAvatar);
            MediaType mediaType = (probeType != null) ? MediaType.parseMediaType(probeType) : MediaType.IMAGE_PNG;

            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CACHE_CONTROL, "public, max-age=86400")
                    .body(new FileSystemResource(latestAvatar));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * Get appearance preferences for the authenticated user.
     */
    @GetMapping("/preferences")
    @Transactional
    public ResponseEntity<UserPreferenceDto> getPreferences(@AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        UserPreference pref = userPreferenceRepository.findByUserId(currentUser.getId())
                .orElseGet(() -> {
                    UserPreference newPref = new UserPreference(currentUser);
                    return userPreferenceRepository.save(newPref);
                });
        return ResponseEntity.ok(new UserPreferenceDto(pref.getTheme(), pref.getMessageDensity(), pref.getFontSize()));
    }

    /**
     * Update appearance preferences for the authenticated user.
     */
    @PutMapping("/preferences")
    @Transactional
    public ResponseEntity<UserPreferenceDto> updatePreferences(
            @RequestBody UpdatePreferencesRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        UserPreference pref = userPreferenceRepository.findByUserId(currentUser.getId())
                .orElseGet(() -> new UserPreference(currentUser));

        if (request != null) {
            if (request.getTheme() != null) {
                String theme = request.getTheme().trim().toLowerCase();
                if (theme.equals("light") || theme.equals("dark") || theme.equals("system")) {
                    pref.setTheme(theme);
                }
            }
            if (request.getMessageDensity() != null) {
                String density = request.getMessageDensity().trim().toLowerCase();
                if (density.equals("compact") || density.equals("comfortable") || density.equals("spacious")) {
                    pref.setMessageDensity(density);
                }
            }
            if (request.getFontSize() != null) {
                String size = request.getFontSize().trim().toLowerCase();
                if (size.equals("small") || size.equals("default") || size.equals("large")) {
                    pref.setFontSize(size);
                }
            }
        }

        UserPreference saved = userPreferenceRepository.save(pref);
        return ResponseEntity.ok(new UserPreferenceDto(saved.getTheme(), saved.getMessageDensity(), saved.getFontSize()));
    }

    private Workspace findPrimaryWorkspace(Long userId) {
        List<WorkspaceMembership> memberships = workspaceMembershipRepository.findByUserId(userId);
        return memberships.isEmpty() ? null : memberships.get(0).getWorkspace();
    }
}


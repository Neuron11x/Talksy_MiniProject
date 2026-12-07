package com.talksy.controller;

import com.talksy.dto.UpdatePreferencesRequest;
import com.talksy.dto.UserPreferenceDto;
import com.talksy.entity.User;
import com.talksy.entity.UserPreference;
import com.talksy.repository.UserPreferenceRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.AuthService;
import com.talksy.service.MediaStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private CurrentUserResolver currentUserResolver;

    @Mock
    private AuthService authService;

    @Mock
    private MediaStorageService mediaStorageService;

    @Mock
    private UserPreferenceRepository userPreferenceRepository;

    @Mock
    private Jwt jwt;

    private UserController userController;
    private User mockUser;

    @BeforeEach
    void setUp() {
        userController = new UserController(
                userRepository,
                workspaceMembershipRepository,
                currentUserResolver,
                authService,
                mediaStorageService,
                userPreferenceRepository
        );

        mockUser = new User();
        mockUser.setId(101L);
        mockUser.setEmail("alice@test.com");
        mockUser.setFullName("Alice User");
        lenient().when(currentUserResolver.resolve(jwt)).thenReturn(mockUser);
    }

    @Test
    @DisplayName("getPreferences creates and returns default preferences when none exist")
    void testGetPreferencesDefault() {
        when(userPreferenceRepository.findByUserId(101L)).thenReturn(Optional.empty());
        when(userPreferenceRepository.save(any(UserPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<UserPreferenceDto> response = userController.getPreferences(jwt);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTheme()).isEqualTo("system");
        assertThat(response.getBody().getMessageDensity()).isEqualTo("comfortable");
        assertThat(response.getBody().getFontSize()).isEqualTo("default");
    }

    @Test
    @DisplayName("getPreferences returns existing saved preferences")
    void testGetPreferencesExisting() {
        UserPreference existing = new UserPreference(mockUser);
        existing.setTheme("dark");
        existing.setMessageDensity("compact");
        existing.setFontSize("large");
        when(userPreferenceRepository.findByUserId(101L)).thenReturn(Optional.of(existing));

        ResponseEntity<UserPreferenceDto> response = userController.getPreferences(jwt);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTheme()).isEqualTo("dark");
        assertThat(response.getBody().getMessageDensity()).isEqualTo("compact");
        assertThat(response.getBody().getFontSize()).isEqualTo("large");
    }

    @Test
    @DisplayName("updatePreferences updates valid preferences and persists to repository")
    void testUpdatePreferencesSuccess() {
        UserPreference existing = new UserPreference(mockUser);
        existing.setTheme("light");
        existing.setMessageDensity("comfortable");
        existing.setFontSize("default");
        when(userPreferenceRepository.findByUserId(101L)).thenReturn(Optional.of(existing));
        when(userPreferenceRepository.save(any(UserPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdatePreferencesRequest request = new UpdatePreferencesRequest("dark", "compact", "small");
        ResponseEntity<UserPreferenceDto> response = userController.updatePreferences(request, jwt);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTheme()).isEqualTo("dark");
        assertThat(response.getBody().getMessageDensity()).isEqualTo("compact");
        assertThat(response.getBody().getFontSize()).isEqualTo("small");

        verify(userPreferenceRepository).save(existing);
    }

    @Test
    @DisplayName("updatePreferences ignores invalid theme and density values")
    void testUpdatePreferencesInvalidValuesIgnored() {
        UserPreference existing = new UserPreference(mockUser);
        existing.setTheme("dark");
        existing.setMessageDensity("spacious");
        existing.setFontSize("large");
        when(userPreferenceRepository.findByUserId(101L)).thenReturn(Optional.of(existing));
        when(userPreferenceRepository.save(any(UserPreference.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UpdatePreferencesRequest request = new UpdatePreferencesRequest("neon", "ultra-wide", "huge");
        ResponseEntity<UserPreferenceDto> response = userController.updatePreferences(request, jwt);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        // Values should remain unchanged because invalid values were ignored
        assertThat(response.getBody().getTheme()).isEqualTo("dark");
        assertThat(response.getBody().getMessageDensity()).isEqualTo("spacious");
        assertThat(response.getBody().getFontSize()).isEqualTo("large");
    }
}


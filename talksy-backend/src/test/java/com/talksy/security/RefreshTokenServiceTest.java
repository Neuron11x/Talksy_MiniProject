package com.talksy.security;

import com.talksy.entity.RefreshToken;
import com.talksy.entity.User;
import com.talksy.repository.RefreshTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    private RefreshTokenService refreshTokenService;

    @BeforeEach
    void setUp() {
        refreshTokenService = new RefreshTokenService(refreshTokenRepository);
        ReflectionTestUtils.setField(refreshTokenService, "expiryDays", 7);
    }

    @Test
    void createsInitialRefreshTokenWithFamilyId() {
        User user = new User();
        user.setId(1L);

        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RefreshTokenService.RotationResult result = refreshTokenService.createRefreshToken(user);

        assertNotNull(result.rawToken());
        assertNotNull(result.refreshToken());
        assertNotNull(result.refreshToken().getFamilyId());
        assertFalse(result.refreshToken().isRevoked());
        assertEquals(user, result.refreshToken().getUser());
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    void rotatesValidTokenAndMaintainsFamilyLineage() {
        User user = new User();
        user.setId(1L);

        RefreshToken existing = new RefreshToken();
        existing.setId(10L);
        existing.setUser(user);
        existing.setFamilyId("family-123");
        existing.setTokenHash("existing-hash");
        existing.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));
        existing.setRevoked(false);

        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(existing));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RefreshTokenService.RotationResult result = refreshTokenService.rotateRefreshToken("raw-token-abc");

        assertNotNull(result.rawToken());
        assertTrue(existing.isRevoked(), "Old token must be marked as revoked");
        assertEquals("family-123", result.refreshToken().getFamilyId(), "Family ID must be preserved");
        assertFalse(result.refreshToken().isRevoked(), "New token must not be revoked");
    }

    @Test
    void detectsReplayAttackAndRevokesEntireFamily() {
        RefreshToken revokedToken = new RefreshToken();
        revokedToken.setId(20L);
        revokedToken.setFamilyId("family-compromised");
        revokedToken.setRevoked(true); // already used!
        revokedToken.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));

        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(revokedToken));

        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () ->
                refreshTokenService.rotateRefreshToken("replayed-token")
        );

        assertTrue(ex.getMessage().contains("reuse detected"));
        verify(refreshTokenRepository).revokeAllByFamilyId("family-compromised");
    }
}

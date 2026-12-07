package com.talksy.security;

import com.talksy.entity.RefreshToken;
import com.talksy.entity.User;
import com.talksy.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

/**
 * Service for opaque refresh token issuance, rotation, and replay revocation.
 *
 * The raw token is sent solely via HttpOnly cookie and is NEVER stored in the database.
 * Only the SHA-256 hash is persisted.
 */
@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${talksy.refresh-token.expiry-days:7}")
    private int expiryDays;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    public record RotationResult(String rawToken, RefreshToken refreshToken) {}

    /**
     * Creates a new initial refresh token (new family) for a user on login or registration.
     */
    @Transactional
    public RotationResult createRefreshToken(User user) {
        String familyId = UUID.randomUUID().toString();
        return createAndSaveToken(user, familyId);
    }

    /**
     * Rotates an existing refresh token:
     * - Validates token existence and expiry
     * - Detects token replay (if already revoked) and immediately invalidates the entire token family
     * - Marks old token as revoked and issues a new token in the same family
     */
    @Transactional
    public RotationResult rotateRefreshToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadCredentialsException("Refresh token is missing");
        }

        String tokenHash = hashToken(rawToken);
        RefreshToken existingToken = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));

        if (existingToken.isRevoked()) {
            // Replay attack detected: someone is reusing an already-rotated token!
            // Revoke all tokens belonging to this family to lock out the attacker.
            refreshTokenRepository.revokeAllByFamilyId(existingToken.getFamilyId());
            throw new BadCredentialsException("Refresh token reuse detected. All sessions in this chain have been revoked.");
        }

        if (existingToken.getExpiresAt().isBefore(Instant.now())) {
            throw new BadCredentialsException("Refresh token has expired");
        }

        // Invalidate the consumed token
        existingToken.setRevoked(true);
        refreshTokenRepository.save(existingToken);

        // Issue new token in the same rotation family
        return createAndSaveToken(existingToken.getUser(), existingToken.getFamilyId());
    }

    /**
     * Revokes a refresh token on logout.
     */
    @Transactional
    public void revokeToken(String rawToken) {
        if (rawToken != null && !rawToken.isBlank()) {
            String tokenHash = hashToken(rawToken);
            refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(token -> {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
            });
        }
    }

    /**
     * Revokes all refresh tokens for a user (e.g., password change or account compromise).
     */
    @Transactional
    public void revokeAllUserTokens(Long userId) {
        refreshTokenRepository.revokeAllByUserId(userId);
    }

    private RotationResult createAndSaveToken(User user, String familyId) {
        String rawToken = generateRawToken();
        String tokenHash = hashToken(rawToken);

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setFamilyId(familyId);
        refreshToken.setTokenHash(tokenHash);
        refreshToken.setExpiresAt(Instant.now().plus(expiryDays, ChronoUnit.DAYS));
        refreshToken.setRevoked(false);

        RefreshToken saved = refreshTokenRepository.save(refreshToken);
        return new RotationResult(rawToken, saved);
    }

    public int getExpiryDays() {
        return expiryDays;
    }

    /**
     * Generates a 64-character URL-safe random string (48 random bytes).
     */
    private String generateRawToken() {
        byte[] randomBytes = new byte[48];
        secureRandom.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    /**
     * Computes the SHA-256 hex string of the given raw token string.
     */
    public String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encodedhash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder(2 * encodedhash.length);
            for (byte b : encodedhash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
}

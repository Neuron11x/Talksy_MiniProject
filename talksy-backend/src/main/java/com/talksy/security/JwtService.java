package com.talksy.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.talksy.entity.User;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

/**
 * Service for issuing and signing JWT access tokens using HMAC-SHA256.
 */
@Service
public class JwtService {

    @Value("${talksy.jwt.secret}")
    private String secret;

    @Value("${talksy.jwt.access-token-expiry-seconds:900}")
    private long accessTokenExpirySeconds;

    @Value("${talksy.jwt.issuer:talksy-backend}")
    private String issuer;

    private SecretKey secretKey;

    @PostConstruct
    public void init() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT secret configuration 'talksy.jwt.secret' must not be blank");
        }

        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
            if (keyBytes.length < 32) {
                // If base64 decoded to fewer than 32 bytes, fall back to raw string bytes
                keyBytes = secret.getBytes(StandardCharsets.UTF_8);
            }
        } catch (IllegalArgumentException e) {
            keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        }

        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT secret must be at least 256 bits (32 bytes) for HS256");
        }

        this.secretKey = new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    /**
     * Issues a new signed JWT access token for the given user.
     */
    public String generateAccessToken(User user) {
        try {
            JWSSigner signer = new MACSigner(secretKey);

            Instant now = Instant.now();
            Instant expiresAt = now.plusSeconds(accessTokenExpirySeconds);

            JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .subject(user.getEmail())
                    .claim("userId", user.getId())
                    .claim("email", user.getEmail())
                    .claim("fullName", user.getFullName())
                    .claim("role", user.getRole())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiresAt))
                    .build();

            SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate JWT access token", e);
        }
    }

    public SecretKey getSecretKey() {
        return secretKey;
    }

    public long getAccessTokenExpirySeconds() {
        return accessTokenExpirySeconds;
    }

    public String getIssuer() {
        return issuer;
    }
}

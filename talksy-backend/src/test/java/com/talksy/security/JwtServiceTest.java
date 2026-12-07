package com.talksy.security;

import com.nimbusds.jwt.SignedJWT;
import com.talksy.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        // 256-bit test secret in Base64
        ReflectionTestUtils.setField(jwtService, "secret", "dGVzdC1vbmx5LXNlY3JldC10aGlzLWlzLTY0LWJ5dGVzLWxvbmctZm9yLXRlc3RpbmctcHVycG9zZXMtb25seQ==");
        ReflectionTestUtils.setField(jwtService, "accessTokenExpirySeconds", 900L);
        ReflectionTestUtils.setField(jwtService, "issuer", "talksy-backend");
        jwtService.init();
    }

    @Test
    void generatesValidSignedJwtWithExpectedClaims() throws Exception {
        User user = new User();
        user.setId(42L);
        user.setEmail("alex@talksy.com");
        user.setFullName("Alex Chen");
        user.setRole("OWNER");

        String token = jwtService.generateAccessToken(user);
        assertNotNull(token);
        assertFalse(token.isBlank());

        SignedJWT signedJWT = SignedJWT.parse(token);
        assertEquals("talksy-backend", signedJWT.getJWTClaimsSet().getIssuer());
        assertEquals("alex@talksy.com", signedJWT.getJWTClaimsSet().getSubject());
        assertEquals(42L, signedJWT.getJWTClaimsSet().getLongClaim("userId"));
        assertEquals("alex@talksy.com", signedJWT.getJWTClaimsSet().getStringClaim("email"));
        assertEquals("Alex Chen", signedJWT.getJWTClaimsSet().getStringClaim("fullName"));
        assertEquals("OWNER", signedJWT.getJWTClaimsSet().getStringClaim("role"));
        assertNotNull(signedJWT.getJWTClaimsSet().getExpirationTime());
    }
}

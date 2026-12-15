package com.globallogix.auth;

import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.security.JwtUtil;
import com.globallogix.auth.security.TokenService.RefreshIdentity;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilTest {
    private static final String TEST_KEY = "local-jwt-test-key-not-for-production";
    private static final String USERNAME = "test-user";
    private final JwtUtil tokens = new JwtUtil(TEST_KEY, 60_000L, 120_000L);

    @Test
    void acceptsEachTokenOnlyForItsPurpose() {
        User user = User.builder().id(1L).username(USERNAME)
                .verificationStatus(VerificationDocumentsStatus.NOT_VERIFIED).build();
        UUID sessionId = UUID.randomUUID();
        String access = tokens.generateToken(user, sessionId);
        String refresh = tokens.generateRefreshToken(user, sessionId);
        String rotated = tokens.generateRefreshToken(user, sessionId);

        assertEquals(Optional.of(USERNAME), tokens.findAccessSubject(access));
        assertTrue(tokens.findAccessSubject(refresh).isEmpty());
        var identity = new RefreshIdentity(USERNAME, sessionId);
        assertEquals(Optional.of(identity), tokens.findRefreshIdentity(refresh));
        assertEquals(Optional.of(identity), tokens.findRefreshIdentity(rotated));
        assertTrue(tokens.findRefreshIdentity(access).isEmpty());
        assertNotEquals(tokenId(refresh), tokenId(rotated));
    }

    @Test
    void rejectsRefreshTokenWithoutSessionId() {
        String refresh = Jwts.builder().setSubject(USERNAME).claim("type", "refresh")
                .setExpiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(TEST_KEY.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();

        assertTrue(tokens.findRefreshIdentity(refresh).isEmpty());
    }

    private String tokenId(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(TEST_KEY.getBytes(StandardCharsets.UTF_8)))
                .build().parseClaimsJws(token).getBody().getId();
    }
}

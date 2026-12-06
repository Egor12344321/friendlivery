package com.globallogix.auth;

import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.security.JwtUtil;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtUtilTest {
    private static final String TEST_KEY = "local-jwt-test-key-not-for-production";
    private static final String USERNAME = "test-user";
    private final JwtUtil tokens = new JwtUtil();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tokens, "secret", TEST_KEY);
        ReflectionTestUtils.setField(tokens, "expiration", 60_000L);
        ReflectionTestUtils.setField(tokens, "refreshExpiration", 120_000L);
    }

    @Test
    void acceptsEachTokenOnlyForItsPurpose() {
        User user = User.builder().id(1L).username(USERNAME)
                .verificationStatus(VerificationDocumentsStatus.NOT_VERIFIED).build();
        String access = tokens.generateToken(user);
        String refresh = tokens.generateRefreshToken(user);

        assertEquals(Optional.of(USERNAME), tokens.findAccessSubject(access));
        assertTrue(tokens.findAccessSubject(refresh).isEmpty());
        assertEquals(Optional.of(USERNAME), tokens.findRefreshSubject(refresh));
        assertTrue(tokens.findRefreshSubject(access).isEmpty());
        assertNotEquals(refresh, tokens.generateRefreshToken(user));
    }

    @Test
    void acceptsLegacyTokenOnlyForRefresh() {
        String refresh = Jwts.builder().setSubject(USERNAME)
                .setExpiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(TEST_KEY.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();

        assertEquals(Optional.of(USERNAME), tokens.findRefreshSubject(refresh));
        assertTrue(tokens.findAccessSubject(refresh).isEmpty());
    }
}

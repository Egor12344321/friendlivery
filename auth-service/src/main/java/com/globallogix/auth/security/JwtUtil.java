package com.globallogix.auth.security;

import com.globallogix.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class JwtUtil implements TokenService {
    private static final String TOKEN_TYPE = "type";
    private static final String SESSION_ID = "sid";
    private static final String ACCESS = "access";
    private static final String REFRESH = "refresh";

    private final SecretKey signingKey;
    private final long expiration;
    private final long refreshExpiration;

    public JwtUtil(@Value("${jwt.secret}") String secret,
                   @Value("${jwt.expiration}") long expiration,
                   @Value("${jwt.expiration.refresh}") long refreshExpiration) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (!StringUtils.hasText(secret) || keyBytes.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 UTF-8 bytes");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expiration = expiration;
        this.refreshExpiration = refreshExpiration;
    }

    @Override
    public Optional<String> findAccessSubject(String token) {
        return readClaims(token)
                .filter(claims -> ACCESS.equals(claims.get(TOKEN_TYPE)))
                .map(Claims::getSubject);
    }

    @Override
    public Optional<RefreshIdentity> findRefreshIdentity(String token) {
        return readClaims(token).flatMap(this::refreshIdentity);
    }

    private Optional<Claims> readClaims(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(signingKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            if (claims.getExpiration() == null || !StringUtils.hasText(claims.getSubject())) {
                return Optional.empty();
            }
            return Optional.of(claims);
        } catch (JwtException | IllegalArgumentException invalidToken) {
            return Optional.empty();
        }
    }

    private Optional<RefreshIdentity> refreshIdentity(Claims claims) {
        Object sessionId = claims.get(SESSION_ID);
        if (!REFRESH.equals(claims.get(TOKEN_TYPE)) || !(sessionId instanceof String id)) {
            return Optional.empty();
        }

        try {
            return Optional.of(new RefreshIdentity(claims.getSubject(), UUID.fromString(id)));
        } catch (IllegalArgumentException invalidSessionId) {
            return Optional.empty();
        }
    }

    @Override
    public String generateToken(User userDetails, UUID sessionId) {
        Map<String, Object> claims = new HashMap<>();
        List<String> roles = userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        claims.put("roles", roles);
        claims.put(TOKEN_TYPE, ACCESS);
        claims.put(SESSION_ID, sessionId.toString());
        claims.put("userId", userDetails.getId());
        claims.put("verificationStatus", userDetails.getVerificationStatus().name());
        return Jwts.builder()
                .setClaims(claims)
                .setSubject(userDetails.getUsername())
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + expiration))
                .signWith(signingKey, SignatureAlgorithm.HS256)
                .compact();
    }

    @Override
    public String generateRefreshToken(User userDetails, UUID sessionId) {
        return Jwts.builder()
                .claim(TOKEN_TYPE, REFRESH)
                .claim(SESSION_ID, sessionId.toString())
                // sid остаётся прежним при обновлении, а jti уникален для каждого refresh-токена.
                .setId(UUID.randomUUID().toString())
                .setSubject(userDetails.getUsername())
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + refreshExpiration))
                .signWith(signingKey, SignatureAlgorithm.HS256)
                .compact();
    }
}

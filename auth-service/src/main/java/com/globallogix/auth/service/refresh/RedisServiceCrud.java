package com.globallogix.auth.service.refresh;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RedisServiceCrud implements RefreshTokenStore {
    private static final String SESSION_KEY_PREFIX = "auth:refresh-session:";

    private static final RedisScript<Long> ROTATE = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if not current then
                return 0
            end
            if current ~= ARGV[1] then
                return -1
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);
    private final StringRedisTemplate redisTemplate;

    @Value("${jwt.expiration.refresh}")
    private long refreshLifetimeMillis;

    @Override
    public void saveSession(UUID sessionId, String refreshToken) {
        redisTemplate.opsForValue().set(sessionKey(sessionId), hash(refreshToken),
                Duration.ofMillis(refreshLifetimeMillis));
    }

    @Override
    public RotationResult rotateIfMatches(UUID sessionId, String expectedToken, String newToken) {
        Long result = redisTemplate.execute(ROTATE, List.of(sessionKey(sessionId)),
                hash(expectedToken), hash(newToken), Long.toString(refreshLifetimeMillis));
        return rotationResult(result);
    }

    @Override
    public void deleteSession(UUID sessionId) {
        redisTemplate.delete(sessionKey(sessionId));
    }

    private RotationResult rotationResult(Long result) {
        if (Long.valueOf(1).equals(result)) {
            return RotationResult.REPLACED;
        }
        if (Long.valueOf(0).equals(result)) {
            return RotationResult.MISSING;
        }
        if (Long.valueOf(-1).equals(result)) {
            return RotationResult.MISMATCH;
        }
        throw new IllegalStateException("Refresh rotation returned an unexpected result");
    }

    private String sessionKey(UUID sessionId) {
        return SESSION_KEY_PREFIX + sessionId;
    }

    private String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailableAlgorithm) {
            throw new IllegalStateException("SHA-256 недоступен", unavailableAlgorithm);
        }
    }
}

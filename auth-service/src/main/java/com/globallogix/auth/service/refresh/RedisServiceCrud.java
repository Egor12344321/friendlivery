package com.globallogix.auth.service.refresh;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class RedisServiceCrud implements RefreshTokenStore {
    private static final String CACHE_KEY_PREFIX = "refresh:";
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
    private static final RedisScript<Long> DELETE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    @Value("${jwt.expiration.refresh}")
    private long refreshLifetimeMillis;

    @Override
    public void saveRefreshToCache(String token, String username) {
        redisTemplate.opsForValue().set(CACHE_KEY_PREFIX + username, token, Duration.ofMillis(refreshLifetimeMillis));
        log.info("Refresh token saved to cache successfully");
    }

    @Override
    public RotationResult rotateIfMatches(String username, String expectedToken, String newToken) {
        Long result = redisTemplate.execute(ROTATE, List.of(CACHE_KEY_PREFIX + username),
                expectedToken, newToken, Long.toString(refreshLifetimeMillis));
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

    @Override
    public void deleteIfMatches(String username, String expectedToken) {
        Long deleted = redisTemplate.execute(DELETE, List.of(CACHE_KEY_PREFIX + username), expectedToken);
        log.debug("Refresh session deleted: {}", Long.valueOf(1).equals(deleted));
    }
}

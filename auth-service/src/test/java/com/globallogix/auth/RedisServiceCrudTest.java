package com.globallogix.auth;

import com.globallogix.auth.service.refresh.RedisServiceCrud;
import com.globallogix.auth.service.refresh.RefreshTokenStore.RotationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisServiceCrudTest {
    private static final String ORIGINAL_HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static final String NEW_HASH = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824";
    private static final long TTL_MS = 60_000L;

    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> values;
    private RedisServiceCrud store;

    @BeforeEach
    void setUp() {
        store = new RedisServiceCrud(redis);
        ReflectionTestUtils.setField(store, "refreshLifetimeMillis", TTL_MS);
    }

    @Test
    void savesAndRotatesOnlyHashesUnderTheSameSessionKey() {
        UUID sessionId = UUID.randomUUID();
        String key = "auth:refresh-session:" + sessionId;
        when(redis.opsForValue()).thenReturn(values);
        when(redis.<Long>execute(any(), eq(List.of(key)),
                eq(ORIGINAL_HASH), eq(NEW_HASH), eq("60000"))).thenReturn(1L);

        store.saveSession(sessionId, "abc");
        RotationResult rotation = store.rotateIfMatches(sessionId, "abc", "hello");

        verify(values).set(key, ORIGINAL_HASH, Duration.ofMillis(TTL_MS));
        assertEquals(RotationResult.REPLACED, rotation);
    }
}

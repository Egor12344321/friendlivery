package com.globallogix.auth.service.refresh;

public interface RefreshTokenStore {

    enum RotationResult {
        REPLACED, MISSING, MISMATCH
    }

    void saveRefreshToCache(String token, String username);

    RotationResult rotateIfMatches(String username, String expectedToken, String newToken);

    void deleteIfMatches(String username, String expectedToken);
}

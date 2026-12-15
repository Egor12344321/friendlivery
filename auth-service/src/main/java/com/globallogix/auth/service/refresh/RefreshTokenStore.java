package com.globallogix.auth.service.refresh;

import java.util.UUID;

public interface RefreshTokenStore {

    enum RotationResult {
        REPLACED, MISSING, MISMATCH
    }

    void saveSession(UUID sessionId, String refreshToken);

    RotationResult rotateIfMatches(UUID sessionId, String expectedToken, String newToken);

    void deleteSession(UUID sessionId);
}

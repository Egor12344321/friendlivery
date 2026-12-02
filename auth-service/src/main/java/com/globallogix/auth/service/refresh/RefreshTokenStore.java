package com.globallogix.auth.service.refresh;

import java.util.Optional;

public interface RefreshTokenStore {

    void saveRefreshToCache(String token, String username);

    void deleteTokenFromCache(String username);

    Optional<String> getRefreshTokenFromCache(String username);
}

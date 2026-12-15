package com.globallogix.auth.security;

import com.globallogix.auth.entity.User;

import java.util.Optional;
import java.util.UUID;

public interface TokenService {

    Optional<String> findAccessSubject(String token);

    Optional<RefreshIdentity> findRefreshIdentity(String token);

    String generateToken(User userDetails, UUID sessionId);

    String generateRefreshToken(User userDetails, UUID sessionId);

    record RefreshIdentity(String username, UUID sessionId) {
    }
}

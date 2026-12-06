package com.globallogix.auth.security;

import com.globallogix.auth.entity.User;

import java.util.Optional;

public interface TokenService {

    Optional<String> findAccessSubject(String token);

    Optional<String> findRefreshSubject(String token);

    String generateToken(User userDetails);

    String generateRefreshToken(User userDetails);
}

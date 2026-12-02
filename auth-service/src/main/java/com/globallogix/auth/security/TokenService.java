package com.globallogix.auth.security;

import com.globallogix.auth.entity.User;

public interface TokenService {

    String extractUsername(String token);

    String generateToken(User userDetails);

    String generateRefreshToken(User userDetails);

    Boolean validateToken(String token);
}

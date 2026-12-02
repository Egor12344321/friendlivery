package com.globallogix.gateway.util;

import java.util.List;

public interface AccessTokenVerifier {

    Boolean validateToken(String token);

    Object extractUserId(String token);

    String extractUserVerificationStatus(String token);

    List<String> extractUserRoles(String token);
}

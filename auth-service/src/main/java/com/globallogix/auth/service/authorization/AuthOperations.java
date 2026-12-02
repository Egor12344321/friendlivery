package com.globallogix.auth.service.authorization;

import com.globallogix.auth.dto.request.AuthRequest;
import com.globallogix.auth.dto.request.RegisterRequest;
import com.globallogix.auth.dto.response.authorization.AuthResponse;

public interface AuthOperations {

    AuthResponse register(RegisterRequest request);

    AuthResponse authenticate(AuthRequest request);

    void logout(String token);
}

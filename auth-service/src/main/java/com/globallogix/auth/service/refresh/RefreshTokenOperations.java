package com.globallogix.auth.service.refresh;

import com.globallogix.auth.dto.response.authorization.UpdateTokens;

public interface RefreshTokenOperations {

    UpdateTokens updateTokens(String refresh);
}

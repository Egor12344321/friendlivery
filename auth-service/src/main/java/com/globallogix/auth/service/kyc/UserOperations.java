package com.globallogix.auth.service.kyc;

import java.util.Optional;

public interface UserOperations {

    void becomeSender(String username);

    Optional<String> findUserEmail(Long userId);
}

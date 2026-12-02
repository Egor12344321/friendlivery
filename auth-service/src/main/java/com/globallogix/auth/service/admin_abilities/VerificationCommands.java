package com.globallogix.auth.service.admin_abilities;

public interface VerificationCommands {

    void approveVerification(Long userId);

    void cancelVerification(Long userId);
}

package com.globallogix.auth.service.kyc;


import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.enums.UserRoles;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.exception.UserNotFoundException;
import com.globallogix.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService implements UserOperations {
    private final UserRepository userRepository;

    public void updateVerificationStatus(VerificationDocumentsStatus status, String username){
        log.debug("Started updating verification status");
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UserNotFoundException("User with this username not found"));
        user.setVerificationStatus(status);
        userRepository.save(user);
        log.info("Verification status was updated to {}", status);
    }

    @Override
    public void becomeSender(String username){
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UserNotFoundException("User with this username not found"));
        user.getRoles().add(UserRoles.SENDER);
        userRepository.save(user);
        log.info("Added SENDER role successfully");
    }


    @Override
    public Optional<String> findUserEmail(Long userId) {
        return userRepository.findById(userId).map(User::getEmail);
    }
}

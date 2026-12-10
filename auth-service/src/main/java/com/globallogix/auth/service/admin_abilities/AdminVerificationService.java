package com.globallogix.auth.service.admin_abilities;


import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.UserDocuments;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.exception.UserNotFoundException;
import com.globallogix.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminVerificationService implements VerificationCommands {
    private final UserRepository userRepository;

    @Transactional
    @Override
    public void approveVerification(Long userId){
        User user = findUserForDecision(userId);
        UserDocuments documents = user.getDocuments();
        if (documents == null || documents.getDocumentsVerificationStatus() != VerificationDocumentsStatus.IN_PROCESS) {
            throw new IllegalStateException("Нет заявки, ожидающей подтверждения");
        }
        documents.setDocumentsVerificationStatus(VerificationDocumentsStatus.VERIFIED);
        user.setVerificationStatus(VerificationDocumentsStatus.VERIFIED);
    }

    @Transactional
    @Override
    public void cancelVerification(Long userId){
        User user = findUserForDecision(userId);
        if (user.getDocuments() != null) {
            user.getDocuments().setDocumentsVerificationStatus(VerificationDocumentsStatus.CANCELLED);
        }
        user.setVerificationStatus(VerificationDocumentsStatus.CANCELLED);
    }

    private User findUserForDecision(Long userId) {
        return userRepository.findForKycById(userId)
                .orElseThrow(() -> new UserNotFoundException("Пользователь с таким id: " + userId + " - не найден"));
    }
}

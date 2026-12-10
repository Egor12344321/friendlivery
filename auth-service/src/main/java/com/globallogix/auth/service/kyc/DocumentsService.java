package com.globallogix.auth.service.kyc;


import com.globallogix.auth.dto.request.DocumentVerificationRequest;
import com.globallogix.auth.dto.response.documents.DocumentVerificationResponse;
import com.globallogix.auth.entity.User;
import com.globallogix.auth.entity.UserDocuments;
import com.globallogix.auth.entity.enums.VerificationDocumentsStatus;
import com.globallogix.auth.exception.UserNotFoundException;
import com.globallogix.auth.repository.UserDocumentRepository;
import com.globallogix.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentsService implements DocumentOperations {
    private final UserDocumentRepository userDocumentRepository;
    private final UserRepository userRepository;


    @Transactional
    @Override
    public DocumentVerificationResponse uploadDocuments(DocumentVerificationRequest request, String username){
        log.info("KYC-SERVICE: Starting uploading documents");
        User user = userRepository.findForKycByUsername(username)
                .orElseThrow(() -> new UserNotFoundException("Пользователь для загрузки документов не найден"));
        if (user.getVerificationStatus() == VerificationDocumentsStatus.VERIFIED) {
            throw new IllegalStateException("Личность уже подтверждена");
        }
        UserDocuments documents = user.getDocuments();
        if (documents == null) {
            documents = UserDocuments.builder().user(user).build();
            user.setDocuments(documents);
        }
        documents.setLinkToPhoto(request.documentPageUrl());
        documents.setLinkToSelfie(request.photoWithPassportUrl());
        documents.setDocumentsVerificationStatus(VerificationDocumentsStatus.IN_PROCESS);
        user.setVerificationStatus(VerificationDocumentsStatus.IN_PROCESS);
        UserDocuments savedDocuments = userDocumentRepository.save(documents);
        log.info("KYC documents submitted: userId={}", user.getId());
        return DocumentVerificationResponse.mapFromEntityToResponseSuccess(savedDocuments);
    }
}

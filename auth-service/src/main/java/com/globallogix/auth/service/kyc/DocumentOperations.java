package com.globallogix.auth.service.kyc;

import com.globallogix.auth.dto.request.DocumentVerificationRequest;
import com.globallogix.auth.dto.response.documents.DocumentVerificationResponse;

public interface DocumentOperations {

    DocumentVerificationResponse uploadDocuments(DocumentVerificationRequest request, String username);
}

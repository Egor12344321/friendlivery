package com.globallogix.auth.service.admin_abilities;

import com.globallogix.auth.dto.response.admin.VerificationViewByAdminResponse;

public interface VerificationQueries {

    VerificationViewByAdminResponse viewDocumentsInProgress();

    VerificationViewByAdminResponse viewDocumentsVerified();

    VerificationViewByAdminResponse viewDocumentsNotVerified();
}

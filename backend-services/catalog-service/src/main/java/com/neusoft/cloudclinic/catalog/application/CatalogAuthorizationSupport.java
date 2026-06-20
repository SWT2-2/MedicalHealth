package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;

final class CatalogAuthorizationSupport {

    private CatalogAuthorizationSupport() {
    }

    static void requireAdmin(CurrentUserInfo currentUser) {
        if (currentUser == null || !"ADMIN".equals(currentUser.getActiveRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "only administrators can maintain catalog data");
        }
    }
}

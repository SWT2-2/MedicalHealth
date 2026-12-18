package com.neusoft.cloudclinic.common.cache;

public final class RedisCacheKeys {

    public static final String PREFIX = "cloudclinic:";
    public static final String AUTH_CAPTCHA_PREFIX = "cloudclinic:auth:captcha:";
    public static final String AUTH_ACCOUNT_VERSION_PREFIX = "cloudclinic:auth:account-version:";
    public static final String AUTH_ROLE_PERMISSIONS_PREFIX = "cloudclinic:auth:role-perms:";
    public static final String CATALOG_DEPARTMENTS_PREFIX = "cloudclinic:catalog:departments:";
    public static final String CATALOG_MEDICINE_PREFIX = "cloudclinic:catalog:medicine:";
    public static final String CATALOG_MEDICAL_ITEM_PREFIX = "cloudclinic:catalog:medical-item:";

    private RedisCacheKeys() {
    }

    public static String authCaptcha(String captchaId) {
        return AUTH_CAPTCHA_PREFIX + captchaId;
    }

    public static String authAccountVersion(Long accountId) {
        return AUTH_ACCOUNT_VERSION_PREFIX + accountId;
    }

    public static String authRolePermissions(String roleCode) {
        return AUTH_ROLE_PERMISSIONS_PREFIX + roleCode;
    }

    public static String catalogDepartments(String statusKey) {
        return CATALOG_DEPARTMENTS_PREFIX + statusKey;
    }

    public static String catalogMedicine(Long medicineId) {
        return CATALOG_MEDICINE_PREFIX + medicineId;
    }

    public static String catalogMedicalItem(Long itemId) {
        return CATALOG_MEDICAL_ITEM_PREFIX + itemId;
    }
}

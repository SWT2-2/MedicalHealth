package com.neusoft.cloudclinic.common.validation;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;

public final class ChineseResidentIdCardUtils {

    private static final int ID_CARD_LENGTH = 18;
    private static final int[] WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
    private static final char[] CHECK_CODES = {'1', '0', 'X', '9', '8', '7', '6', '5', '4', '3', '2'};
    private static final DateTimeFormatter BIRTH_DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuuMMdd")
            .withResolverStyle(ResolverStyle.STRICT);

    private ChineseResidentIdCardUtils() {
    }

    public static String normalize(String idCardNo) {
        return idCardNo == null ? null : idCardNo.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isValid(String idCardNo) {
        String normalized = normalize(idCardNo);
        if (normalized == null || normalized.length() != ID_CARD_LENGTH) {
            return false;
        }
        if (!normalized.substring(0, 17).chars().allMatch(Character::isDigit)) {
            return false;
        }
        char last = normalized.charAt(17);
        if (!(Character.isDigit(last) || last == 'X')) {
            return false;
        }
        if (!isValidBirthDate(normalized.substring(6, 14))) {
            return false;
        }
        return calculateCheckCode(normalized.substring(0, 17)) == last;
    }

    public static String requireValid(String idCardNo) {
        if (!isValid(idCardNo)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "居民身份证号格式不正确");
        }
        return normalize(idCardNo);
    }

    private static boolean isValidBirthDate(String yyyyMMdd) {
        try {
            LocalDate birthDate = LocalDate.parse(yyyyMMdd, BIRTH_DATE_FORMATTER);
            return !birthDate.isAfter(LocalDate.now());
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private static char calculateCheckCode(String first17Digits) {
        int sum = 0;
        for (int i = 0; i < first17Digits.length(); i++) {
            sum += (first17Digits.charAt(i) - '0') * WEIGHTS[i];
        }
        return CHECK_CODES[sum % 11];
    }
}

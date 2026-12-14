package com.neusoft.cloudclinic.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.neusoft.cloudclinic.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

class ChineseResidentIdCardUtilsTest {

    @Test
    void validatesResidentIdCardChecksumAndBirthDate() {
        assertThat(ChineseResidentIdCardUtils.isValid("110101199001010007")).isTrue();
        assertThat(ChineseResidentIdCardUtils.isValid("11010119900101000X")).isFalse();
        assertThat(ChineseResidentIdCardUtils.isValid("110101199013010006")).isFalse();
        assertThat(ChineseResidentIdCardUtils.isValid("110101200002300001")).isFalse();
        assertThat(ChineseResidentIdCardUtils.isValid("110101209901010009")).isFalse();
        assertThat(ChineseResidentIdCardUtils.isValid("A10101199001010007")).isFalse();
    }

    @Test
    void normalizesLowercaseCheckCode() {
        assertThat(ChineseResidentIdCardUtils.requireValid("11010519491231002x"))
                .isEqualTo("11010519491231002X");
    }

    @Test
    void rejectsInvalidResidentIdCard() {
        assertThatThrownBy(() -> ChineseResidentIdCardUtils.requireValid("123456"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("居民身份证号格式不正确");
    }
}

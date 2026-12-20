package com.neusoft.cloudclinic.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SensitiveDataMaskerTest {

    @Test
    void masksMobilePhoneIdCardAndName() {
        assertThat(SensitiveDataMasker.maskPhone("13812345678")).isEqualTo("138****5678");
        assertThat(SensitiveDataMasker.maskPhone("138-1234-5678")).isEqualTo("138****5678");
        assertThat(SensitiveDataMasker.maskIdCard("110101199003074567")).isEqualTo("110101********4567");
        assertThat(SensitiveDataMasker.maskName("张三")).isEqualTo("张*");
        assertThat(SensitiveDataMasker.maskName("欧阳娜娜")).isEqualTo("欧***");
    }

    @Test
    void nullBlankAndShortValuesAreHandledSafely() {
        assertThat(SensitiveDataMasker.maskPhone(null)).isEmpty();
        assertThat(SensitiveDataMasker.maskIdCard(null)).isEmpty();
        assertThat(SensitiveDataMasker.maskName(null)).isEmpty();
        assertThat(SensitiveDataMasker.maskPhone("   ")).isEqualTo("   ");
        assertThat(SensitiveDataMasker.maskIdCard("   ")).isEqualTo("   ");
        assertThat(SensitiveDataMasker.maskName("   ")).isEqualTo("   ");
        assertThat(SensitiveDataMasker.maskPhone("1234")).isEqualTo("****");
        assertThat(SensitiveDataMasker.maskIdCard("1234")).isEqualTo("****");
        assertThat(SensitiveDataMasker.maskName("张")).isEqualTo("*");
        assertThat(SensitiveDataMasker.maskPhone("1381234567")).isEqualTo("138****4567");
    }
}

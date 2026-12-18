package com.neusoft.cloudclinic.prescription.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * P2-13: the prescription unit price must reject sub-cent precision.
 */
class PrescriptionAmountPrecisionValidationTest {

    private <T> Set<ConstraintViolation<T>> validate(T value) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(value);
        }
    }

    @Test
    void rejectsUnitPriceWithThreeDecimals() {
        PrescriptionItemRequest request = item(new BigDecimal("10.001"));

        Set<ConstraintViolation<PrescriptionItemRequest>> violations = validate(request);

        assertThat(violations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("unitPrice"));
    }

    @Test
    void acceptsUnitPriceWithTwoDecimals() {
        PrescriptionItemRequest request = item(new BigDecimal("10.01"));

        Set<ConstraintViolation<PrescriptionItemRequest>> violations = validate(request);

        assertThat(violations).isEmpty();
    }

    private PrescriptionItemRequest item(BigDecimal unitPrice) {
        return new PrescriptionItemRequest(1L, "阿莫西林胶囊", "0.5g", "口服", "每日三次", 7, 1, unitPrice, null);
    }
}

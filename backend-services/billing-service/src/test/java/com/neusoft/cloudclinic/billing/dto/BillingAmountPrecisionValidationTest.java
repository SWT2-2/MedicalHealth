package com.neusoft.cloudclinic.billing.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * P2-13: money fields must reject sub-cent precision and the charge item name must match the
 * widened {@code charge_item.item_name VARCHAR(256)} column (P2-14).
 */
class BillingAmountPrecisionValidationTest {

    private static final String TWO_HUNDRED_FIFTY_SIX_CHARS = "名".repeat(256);

    private <T> Set<ConstraintViolation<T>> validate(T value) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(value);
        }
    }

    @Test
    void createChargeBillRejectsThreeDecimalAmount() {
        CreateChargeBillRequest request = createChargeBill(new BigDecimal("10.001"), "检查费");

        Set<ConstraintViolation<CreateChargeBillRequest>> violations = validate(request);

        assertThat(violations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("amount"));
    }

    @Test
    void applyRefundRejectsThreeDecimalAmount() {
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("10.001"), "退费", null, null, null);

        Set<ConstraintViolation<ApplyRefundRequest>> violations = validate(request);

        assertThat(violations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("amount"));
    }

    @Test
    void createChargeBillRejectsItemNameLongerThan256() {
        CreateChargeBillRequest request = createChargeBill(new BigDecimal("10.01"), TWO_HUNDRED_FIFTY_SIX_CHARS + "长");

        Set<ConstraintViolation<CreateChargeBillRequest>> violations = validate(request);

        assertThat(violations).anyMatch(violation ->
                violation.getPropertyPath().toString().equals("itemName"));
    }

    @Test
    void createChargeBillAcceptsTwoDecimalAmountAndMaxLengthItemName() {
        CreateChargeBillRequest request = createChargeBill(new BigDecimal("10.01"), TWO_HUNDRED_FIFTY_SIX_CHARS);

        Set<ConstraintViolation<CreateChargeBillRequest>> violations = validate(request);

        assertThat(violations).isEmpty();
    }

    @Test
    void applyRefundAcceptsTwoDecimalAmount() {
        ApplyRefundRequest request = new ApplyRefundRequest(new BigDecimal("10.01"), "退费", null, null, null);

        Set<ConstraintViolation<ApplyRefundRequest>> violations = validate(request);

        assertThat(violations).isEmpty();
    }

    private CreateChargeBillRequest createChargeBill(BigDecimal amount, String itemName) {
        return new CreateChargeBillRequest("EXAMINATION", 1L, 2L, amount, itemName,
                null, null, null, null, null, null, null, null, null);
    }
}

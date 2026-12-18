package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.catalog.controller.StaffController;
import com.neusoft.cloudclinic.catalog.dto.DisableStaffRequest;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.groups.Default;
import jakarta.validation.Valid;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;

class StaffDisableValidationTest {

    @Test
    void disableEndpointBodyIsValidated() throws Exception {
        Method method = StaffController.class.getMethod("disable", Long.class, DisableStaffRequest.class,
                CurrentUserInfo.class, String.class);

        Parameter requestBody = Arrays.stream(method.getParameters())
                .filter(parameter -> parameter.getType() == DisableStaffRequest.class)
                .findFirst()
                .orElseThrow();

        assertThat(Arrays.stream(requestBody.getAnnotations()).anyMatch(RequestBody.class::isInstance)).isTrue();
        assertThat(Arrays.stream(requestBody.getAnnotations()).anyMatch(Valid.class::isInstance)).isTrue();
    }

    @Test
    void disableReasonIsNotBlank() throws Exception {
        Field reasonField = DisableStaffRequest.class.getDeclaredField("reason");
        assertThat(reasonField.getAnnotation(NotBlank.class)).isNotNull();

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            DisableStaffRequest blank = new DisableStaffRequest();
            blank.setReason("   ");

            Set<ConstraintViolation<DisableStaffRequest>> violations = validator.validate(blank, Default.class);

            assertThat(violations).anyMatch(violation ->
                    violation.getPropertyPath().toString().equals("reason"));
        }
    }
}

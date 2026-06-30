package com.neusoft.cloudclinic.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void recognizesSpringMvcNoResourceFoundByClassNameWithoutWebMvcCompileDependency() {
        Exception ex = new org.springframework.web.servlet.resource.NoResourceFoundException();

        assertThat(handler.isNoResourceFoundException(ex)).isTrue();
    }
}

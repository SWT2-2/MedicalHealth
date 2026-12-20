package com.neusoft.cloudclinic.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/** DEF-011: wrong HTTP methods must be mapped to 405 instead of falling through to 500. */
class GlobalExceptionHandlerMethodNotAllowedTest {

    @Test
    void methodNotSupportedReturns405WithClearCodeAndMessage() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        HttpRequestMethodNotSupportedException ex =
                new HttpRequestMethodNotSupportedException("GET", List.of("POST"));

        ResponseEntity<?> response = handler.handleHttpRequestMethodNotSupported(ex);

        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getBody()).isNotNull();
        var body = (com.neusoft.cloudclinic.common.api.Result<?>) response.getBody();
        assertThat(body.getCode()).isEqualTo(ErrorCode.METHOD_NOT_ALLOWED.name());
        assertThat(body.getMessage()).contains("GET").contains("POST");
    }
}

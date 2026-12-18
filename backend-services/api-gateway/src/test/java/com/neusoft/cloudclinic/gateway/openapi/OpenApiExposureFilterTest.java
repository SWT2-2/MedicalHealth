package com.neusoft.cloudclinic.gateway.openapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class OpenApiExposureFilterTest {

    private final OpenApiExposureFilter filter = new OpenApiExposureFilter();

    @Test
    void returnsNotFoundForDocHtml() {
        assertBlocked("/doc.html");
    }

    @Test
    void returnsNotFoundForSwaggerUiStaticPage() {
        assertBlocked("/swagger-ui/doc.html");
    }

    @Test
    void returnsNotFoundForGatewayApiDocs() {
        assertBlocked("/v3/api-docs");
    }

    @Test
    void returnsNotFoundForServiceApiDocs() {
        assertBlocked("/v3/api-docs/billing");
    }

    @Test
    void passesThroughBusinessPath() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/auth/login").build());
        AtomicBoolean chainInvoked = new AtomicBoolean(false);

        filter.filter(exchange, current -> {
            chainInvoked.set(true);
            current.getResponse().setStatusCode(HttpStatus.OK);
            return Mono.empty();
        }).block();

        assertTrue(chainInvoked.get());
        assertEquals(HttpStatus.OK, exchange.getResponse().getStatusCode());
    }

    private void assertBlocked(String path) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
        AtomicBoolean chainInvoked = new AtomicBoolean(false);

        filter.filter(exchange, current -> {
            chainInvoked.set(true);
            return Mono.empty();
        }).block();

        assertFalse(chainInvoked.get(), "exposed path must not reach downstream chain: " + path);
        assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode(), path);
    }
}

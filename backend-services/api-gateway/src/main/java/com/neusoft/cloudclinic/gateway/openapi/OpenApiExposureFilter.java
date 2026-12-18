package com.neusoft.cloudclinic.gateway.openapi;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(prefix = "cloudclinic.openapi", name = "enabled",
        havingValue = "false", matchIfMissing = true)
public class OpenApiExposureFilter implements WebFilter, Ordered {

    private static final List<PathPattern> HIDDEN_PATH_PATTERNS = List.of(
            PathPatternParser.defaultInstance.parse("/doc.html"),
            PathPatternParser.defaultInstance.parse("/swagger-ui/**"),
            PathPatternParser.defaultInstance.parse("/v3/api-docs"),
            PathPatternParser.defaultInstance.parse("/v3/api-docs/**"));

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (isHiddenPath(request)) {
            exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange);
    }

    private boolean isHiddenPath(ServerHttpRequest request) {
        return HIDDEN_PATH_PATTERNS.stream()
                .anyMatch(pattern -> pattern.matches(request.getPath().pathWithinApplication()));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}

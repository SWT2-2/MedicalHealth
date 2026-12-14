package com.neusoft.cloudclinic.gateway.ws;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.gateway.auth.GatewayAuthProperties;
import com.neusoft.cloudclinic.gateway.auth.GatewayAuthVersionClient;
import com.neusoft.cloudclinic.gateway.auth.GatewayJwtClaims;
import com.neusoft.cloudclinic.gateway.auth.GatewayJwtVerifier;
import com.neusoft.cloudclinic.gateway.auth.GatewayTokenExtractor;
import com.neusoft.cloudclinic.gateway.filter.TraceIdWebFilter;
import com.neusoft.cloudclinic.gateway.support.GatewayErrorWriter;
import com.neusoft.cloudclinic.gateway.support.GatewayExchangeAttributes;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
public class SessionControlAuthWebFilter implements WebFilter, Ordered {

    private final GatewayAuthProperties properties;
    private final GatewayTokenExtractor tokenExtractor;
    private final GatewayJwtVerifier jwtVerifier;
    private final GatewayAuthVersionClient authVersionClient;
    private final GatewayErrorWriter errorWriter;
    private final PathPattern sessionControlPattern;

    public SessionControlAuthWebFilter(GatewayAuthProperties properties, GatewayTokenExtractor tokenExtractor,
            GatewayJwtVerifier jwtVerifier, GatewayAuthVersionClient authVersionClient,
            GatewayErrorWriter errorWriter) {
        this.properties = properties;
        this.tokenExtractor = tokenExtractor;
        this.jwtVerifier = jwtVerifier;
        this.authVersionClient = authVersionClient;
        this.errorWriter = errorWriter;
        this.sessionControlPattern = PathPatternParser.defaultInstance
                .parse(properties.getSessionControlWebSocketPath());
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        // Match with the same PathPattern semantics as the WebSocket handler mapping: it discards
        // matrix parameters on every segment (e.g. /ws;x=1/session-control), which a plain
        // substring/equals check would miss and thereby skip the token-version validation.
        if (!sessionControlPattern.matches(request.getPath().pathWithinApplication())) {
            return chain.filter(exchange);
        }
        if (!isWebSocketUpgrade(request)) {
            return errorWriter.write(exchange, ErrorCode.VALIDATION_FAILED);
        }
        Optional<String> token = tokenExtractor.extract(request);
        if (token.isEmpty()) {
            return errorWriter.write(exchange, ErrorCode.AUTH_REQUIRED);
        }
        try {
            GatewayJwtClaims claims = jwtVerifier.verify(token.get());
            String clientSessionId = resolveClientSessionId(request);
            String traceId = traceId(exchange);
            exchange.getAttributes().put(GatewayExchangeAttributes.JWT_CLAIMS, claims);
            exchange.getAttributes().put(GatewayExchangeAttributes.RAW_TOKEN, token.get());
            exchange.getAttributes().put(GatewayExchangeAttributes.CLIENT_SESSION_ID, clientSessionId);
            ServerHttpRequest mutatedRequest = request.mutate()
                    .headers(headers -> {
                        headers.set(TraceIdWebFilter.TRACE_ID_HEADER, traceId);
                        headers.set(HttpHeaders.AUTHORIZATION, tokenExtractor.toBearerValue(token.get()));
                    })
                    .build();
            ServerWebExchange mutatedExchange = exchange.mutate().request(mutatedRequest).build();
            return authVersionClient.validate(claims, traceId)
                    .then(Mono.defer(() -> chain.filter(mutatedExchange)))
                    .onErrorResume(BusinessException.class,
                            ex -> errorWriter.write(exchange, ex.getErrorCode(), ex.getDetailMessage()));
        } catch (BusinessException ex) {
            return errorWriter.write(exchange, ex.getErrorCode(), ex.getDetailMessage());
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    private boolean isWebSocketUpgrade(ServerHttpRequest request) {
        String upgrade = request.getHeaders().getUpgrade();
        return "websocket".equalsIgnoreCase(upgrade);
    }

    private String resolveClientSessionId(ServerHttpRequest request) {
        String value = request.getQueryParams().getFirst("clientSessionId");
        return value == null || value.isBlank() ? UUID.randomUUID().toString() : value.trim();
    }

    private String traceId(ServerWebExchange exchange) {
        Object traceId = exchange.getAttribute(GatewayExchangeAttributes.TRACE_ID);
        return traceId == null ? UUID.randomUUID().toString() : traceId.toString();
    }
}

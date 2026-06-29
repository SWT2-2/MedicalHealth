package com.neusoft.cloudclinic.gateway.filter;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.gateway.auth.GatewayAuthProperties;
import com.neusoft.cloudclinic.gateway.auth.GatewayAuthVersionClient;
import com.neusoft.cloudclinic.gateway.auth.GatewayJwtClaims;
import com.neusoft.cloudclinic.gateway.auth.GatewayJwtVerifier;
import com.neusoft.cloudclinic.gateway.auth.GatewayTokenExtractor;
import com.neusoft.cloudclinic.gateway.support.GatewayErrorWriter;
import com.neusoft.cloudclinic.gateway.support.GatewayExchangeAttributes;
import java.util.Optional;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.springframework.http.server.PathContainer;
import reactor.core.publisher.Mono;

@Component
public class GatewayAuthenticationFilter implements GlobalFilter, Ordered {

    private final GatewayAuthProperties properties;
    private final GatewayTokenExtractor tokenExtractor;
    private final GatewayJwtVerifier jwtVerifier;
    private final GatewayAuthVersionClient authVersionClient;
    private final GatewayErrorWriter errorWriter;
    private final PathPatternParser pathPatternParser = new PathPatternParser();

    public GatewayAuthenticationFilter(GatewayAuthProperties properties, GatewayTokenExtractor tokenExtractor,
            GatewayJwtVerifier jwtVerifier, GatewayAuthVersionClient authVersionClient, GatewayErrorWriter errorWriter) {
        this.properties = properties;
        this.tokenExtractor = tokenExtractor;
        this.jwtVerifier = jwtVerifier;
        this.authVersionClient = authVersionClient;
        this.errorWriter = errorWriter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getPath().pathWithinApplication().value();
        if (isPublicPath(path) || isSseBypass(request, path) || !requiresAuthentication(path)) {
            return chain.filter(exchange);
        }

        Optional<String> token = tokenExtractor.extract(request);
        if (token.isEmpty()) {
            return errorWriter.write(exchange, ErrorCode.AUTH_REQUIRED);
        }
        try {
            GatewayJwtClaims claims = jwtVerifier.verify(token.get());
            String traceId = traceId(exchange);
            ServerHttpRequest mutatedRequest = request.mutate()
                    .headers(headers -> applyAuthHeaders(headers, token.get(), claims, traceId))
                    .build();
            exchange.getAttributes().put(GatewayExchangeAttributes.JWT_CLAIMS, claims);
            exchange.getAttributes().put(GatewayExchangeAttributes.RAW_TOKEN, token.get());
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
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    private boolean requiresAuthentication(String path) {
        return path.startsWith("/api/")
                || path.equals(properties.getNotificationWebSocketPath());
    }

    private boolean isSseBypass(ServerHttpRequest request, String path) {
        if (!HttpMethod.GET.equals(request.getMethod())) {
            return false;
        }
        if (!request.getQueryParams().containsKey(properties.getStreamAccessTokenParam())) {
            return false;
        }
        return matches(properties.getStreamEventsPattern(), path) || isAiStreamEventsPath(path);
    }

    private boolean isAiStreamEventsPath(String path) {
        String prefix = "/api/ai/stream-sessions/";
        String suffix = "/events";
        return path.startsWith(prefix)
                && path.endsWith(suffix)
                && path.length() > prefix.length() + suffix.length();
    }

    private boolean isPublicPath(String path) {
        return properties.getPublicPaths().stream().anyMatch(pattern -> matches(pattern, path));
    }

    private boolean matches(String pattern, String path) {
        PathPattern pathPattern = pathPatternParser.parse(pattern);
        return pathPattern.matches(PathContainer.parsePath(path));
    }

    private void applyAuthHeaders(HttpHeaders headers, String token, GatewayJwtClaims claims, String traceId) {
        headers.set(HttpHeaders.AUTHORIZATION, tokenExtractor.toBearerValue(token));
        headers.set(TraceIdWebFilter.TRACE_ID_HEADER, traceId);
        headers.set("X-Account-Id", String.valueOf(claims.accountId()));
        headers.set("X-Active-Role", claims.activeRole());
        headers.set("X-Tenant", claims.tenant());
        headers.set("X-Permissions-Version", String.valueOf(claims.permissionsVersion()));
    }

    private String traceId(ServerWebExchange exchange) {
        Object traceId = exchange.getAttribute(GatewayExchangeAttributes.TRACE_ID);
        return traceId == null ? "" : traceId.toString();
    }
}

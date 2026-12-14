package com.neusoft.cloudclinic.common.security;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

public class ServiceTokenProvider {

    private static final int MAX_TRACE_ID_LENGTH = 64;

    private final ServiceTokenProperties serviceTokenProperties;
    private final SecretKey signingKey;

    public ServiceTokenProvider(ServiceTokenProperties serviceTokenProperties) {
        this.serviceTokenProperties = serviceTokenProperties;
        SecuritySecretPolicy.enforce(serviceTokenProperties.getSecret(),
                "cloudclinic.service-token.secret", "SERVICE_TOKEN_SECRET");
        try {
            this.signingKey = Keys.hmacShaKeyFor(
                    serviceTokenProperties.getSecret().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid service token secret", e);
        }
    }

    public static String resolveTraceId(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        String trimmed = traceId.trim();
        return trimmed.length() <= MAX_TRACE_ID_LENGTH ? trimmed : trimmed.substring(0, MAX_TRACE_ID_LENGTH);
    }

    public String generateToken(String callerService, String targetService,
            String scope, String traceId, String tenant) {
        long nowMillis = System.currentTimeMillis();
        Date now = new Date(nowMillis);
        Date expiration = new Date(nowMillis + serviceTokenProperties.getTtlSeconds() * 1000L);

        return Jwts.builder()
                .issuer(serviceTokenProperties.getIssuer())
                .subject(callerService)
                .audience().add(targetService).and()
                .claim("scope", scope)
                .claim("traceId", resolveTraceId(traceId))
                .claim("tenant", tenant)
                .issuedAt(now)
                .expiration(expiration)
                .signWith(signingKey)
                .compact();
    }

    public Jws<Claims> parseAndValidate(String token, String expectedAudience) {
        if (isBlank(token)) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }
        Jws<Claims> jws;
        try {
            var parserBuilder = Jwts.parser()
                    .verifyWith(signingKey)
                    .clockSkewSeconds(serviceTokenProperties.getAllowedClockSkewSeconds());
            if (!isBlank(serviceTokenProperties.getIssuer())) {
                parserBuilder.requireIssuer(serviceTokenProperties.getIssuer());
            }
            jws = parserBuilder.build().parseSignedClaims(token.trim());
        } catch (io.jsonwebtoken.ExpiredJwtException e) {
            throw new BusinessException(ErrorCode.SERVICE_TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }

        Claims claims = jws.getPayload();
        if (claims.getAudience() == null || !claims.getAudience().contains(expectedAudience)) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }

        return jws;
    }

    public void validateScope(Claims claims, String requiredScope) {
        String scope = claims.get("scope", String.class);
        if (scope == null) {
            throw new BusinessException(ErrorCode.SERVICE_SCOPE_DENIED);
        }
        if (scope.equals(requiredScope)) {
            return;
        }
        if (scope.endsWith(".*")) {
            String prefix = scope.substring(0, scope.length() - 1);
            if (requiredScope.startsWith(prefix)) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.SERVICE_SCOPE_DENIED);
    }

    public void validateTraceId(Claims claims, String requestTraceId) {
        String tokenTraceId = claims.get("traceId", String.class);
        if (isBlank(tokenTraceId)) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }
        // Callers that do not propagate the tracing header still authenticate: the trace id is a
        // correlation aid, not a credential. When the caller does send it, it must match the token.
        if (!isBlank(requestTraceId) && !tokenTraceId.trim().equals(requestTraceId.trim())) {
            throw new BusinessException(ErrorCode.SERVICE_AUTH_REQUIRED);
        }
    }

    public Claims parseClaims(String token) {
        var parserBuilder = Jwts.parser().verifyWith(signingKey);
        if (!isBlank(serviceTokenProperties.getIssuer())) {
            parserBuilder.requireIssuer(serviceTokenProperties.getIssuer());
        }
        return parserBuilder
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private SecretKey getSigningKey() {
        return signingKey;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

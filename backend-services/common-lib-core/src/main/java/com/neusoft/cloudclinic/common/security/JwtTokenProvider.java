package com.neusoft.cloudclinic.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

public class JwtTokenProvider {

    private final JwtProperties jwtProperties;
    private final SecretKey signingKey;

    public JwtTokenProvider(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        SecuritySecretPolicy.enforce(jwtProperties.getSigningSecret(),
                "cloudclinic.jwt.signing-secret", "JWT_SIGNING_SECRET");
        try {
            this.signingKey = Keys.hmacShaKeyFor(
                    jwtProperties.getSigningSecret().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid JWT signing secret", e);
        }
    }

    public String generateAccessToken(Long accountId, String activeRole, Set<String> roles,
            Long patientId, Long staffId, Long departmentId, Long profileId,
            String tenant, long permissionsVersion, long tokenVersion) {
        long nowMillis = System.currentTimeMillis();
        Date now = new Date(nowMillis);
        Date expiration = new Date(nowMillis + jwtProperties.getAccessTokenTtlSeconds() * 1000L);

        var builder = Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .issuedAt(now)
                .expiration(expiration)
                .claim("accountId", accountId)
                .claim("activeRole", activeRole)
                .claim("roles", roles)
                .claim("tenant", tenant)
                .claim("permissionsVersion", permissionsVersion)
                .claim("tokenVersion", tokenVersion)
                .claim("expiresAt", expiration.toInstant().toString());

        if (patientId != null) {
            builder.claim("patientId", patientId);
        }
        if (staffId != null) {
            builder.claim("staffId", staffId);
        }
        if (departmentId != null) {
            builder.claim("departmentId", departmentId);
        }
        if (profileId != null) {
            builder.claim("profileId", profileId);
        }

        return builder.signWith(signingKey).compact();
    }

    public Jws<Claims> parseToken(String token) {
        var parserBuilder = Jwts.parser().verifyWith(signingKey);
        if (jwtProperties.getIssuer() != null && !jwtProperties.getIssuer().isBlank()) {
            parserBuilder.requireIssuer(jwtProperties.getIssuer());
        }
        return parserBuilder
                .build()
                .parseSignedClaims(token);
    }

    public Claims parseClaims(String token) {
        return parseToken(token).getPayload();
    }

    public boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public Long getAccountId(Claims claims) {
        Object val = claims.get("accountId");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    public String getActiveRole(Claims claims) {
        return claims.get("activeRole", String.class);
    }

    @SuppressWarnings("unchecked")
    public Set<String> getRoles(Claims claims) {
        Object roles = claims.get("roles");
        if (roles instanceof Collection) {
            return new HashSet<>((Collection<String>) roles);
        }
        return Set.of();
    }

    public Long getPatientId(Claims claims) {
        Object val = claims.get("patientId");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    public Long getStaffId(Claims claims) {
        Object val = claims.get("staffId");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    public Long getDepartmentId(Claims claims) {
        Object val = claims.get("departmentId");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    public Long getProfileId(Claims claims) {
        Object val = claims.get("profileId");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    public String getTenant(Claims claims) {
        return claims.get("tenant", String.class);
    }

    public long getPermissionsVersion(Claims claims) {
        Object val = claims.get("permissionsVersion");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return 0L;
    }

    public long getTokenVersion(Claims claims) {
        Object val = claims.get("tokenVersion");
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return 0L;
    }

    public Instant getExpiresAt(Claims claims) {
        String expiresAt = claims.get("expiresAt", String.class);
        if (expiresAt != null && !expiresAt.isBlank()) {
            return Instant.parse(expiresAt);
        }
        Date expiration = claims.getExpiration();
        return expiration == null ? null : expiration.toInstant();
    }

    private SecretKey getSigningKey() {
        return signingKey;
    }
}

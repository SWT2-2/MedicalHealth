package com.neusoft.cloudclinic.notification.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.security.CurrentUserHolder;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class NotificationJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_SCHEME = "Bearer";

    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper;

    public NotificationJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/api/internal/notifications")
                || path.startsWith("/api/internal/notifications/")
                || path.equals("/api/internal/notification")
                || path.startsWith("/api/internal/notification/")
                || path.equals("/ws/notifications")
                || path.equals("/swagger-ui.html")
                || path.equals("/swagger-ui")
                || path.startsWith("/swagger-ui/")
                || path.equals("/v3/api-docs")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/doc.html")
                || path.equals("/webjars")
                || path.startsWith("/webjars/")
                || path.equals("/knife4j")
                || path.startsWith("/knife4j/")
                || path.equals("/actuator/health");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (!isBearerAuthorization(authorization)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = extractBearerToken(authorization);
        if (token.isBlank()) {
            writeFailure(response, ErrorCode.AUTH_REQUIRED);
            return;
        }

        try {
            Claims claims = jwtTokenProvider.parseClaims(token);
            CurrentUserInfo currentUser = new CurrentUserInfo(
                    jwtTokenProvider.getAccountId(claims),
                    jwtTokenProvider.getActiveRole(claims),
                    jwtTokenProvider.getRoles(claims),
                    jwtTokenProvider.getPatientId(claims),
                    jwtTokenProvider.getStaffId(claims),
                    jwtTokenProvider.getDepartmentId(claims),
                    jwtTokenProvider.getProfileId(claims),
                    jwtTokenProvider.getTenant(claims),
                    jwtTokenProvider.getPermissionsVersion(claims),
                    jwtTokenProvider.getTokenVersion(claims));
            CurrentUserHolder.set(currentUser);
            SecurityContextHolder.getContext().setAuthentication(new NotificationAuthenticationToken(currentUser));
            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            writeFailure(response, ErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            writeFailure(response, ErrorCode.AUTH_REQUIRED);
        }
    }

    private boolean isBearerAuthorization(String authorization) {
        if (authorization == null) {
            return false;
        }
        if (authorization.equals(BEARER_SCHEME)) {
            return true;
        }
        return authorization.length() > BEARER_SCHEME.length()
                && authorization.startsWith(BEARER_SCHEME)
                && Character.isWhitespace(authorization.charAt(BEARER_SCHEME.length()));
    }

    private String extractBearerToken(String authorization) {
        return authorization.substring(BEARER_SCHEME.length()).trim();
    }

    private void writeFailure(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.failure(errorCode));
    }
}

package com.neusoft.cloudclinic.ai.security;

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

public class AiJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private final JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper;

    public AiJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/api/internal/ai/")
                || isAiStreamEventsPath(path)
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/doc.html")
                || path.startsWith("/webjars/")
                || path.startsWith("/knife4j/")
                || path.equals("/actuator/health");
    }

    private boolean isAiStreamEventsPath(String path) {
        String prefix = "/api/ai/stream-sessions/";
        String suffix = "/events";
        return path.startsWith(prefix)
                && path.endsWith(suffix)
                && path.length() > prefix.length() + suffix.length();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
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
            SecurityContextHolder.getContext().setAuthentication(new AiAuthenticationToken(currentUser));
            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            writeFailure(response, ErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            writeFailure(response, ErrorCode.AUTH_REQUIRED);
        }
    }

    private void writeFailure(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.failure(errorCode));
    }
}

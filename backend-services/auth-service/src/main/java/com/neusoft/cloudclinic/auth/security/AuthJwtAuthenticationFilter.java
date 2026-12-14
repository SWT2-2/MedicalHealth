package com.neusoft.cloudclinic.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.auth.domain.UserAccount;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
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
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class AuthJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final UserAccountRepository userAccountRepository;
    private final ObjectMapper objectMapper;

    public AuthJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
            UserAccountRepository userAccountRepository,
            ObjectMapper objectMapper) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userAccountRepository = userAccountRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/api/auth/login")
                || path.equals("/api/auth/captcha")
                || path.equals("/api/auth/refresh")
                || path.startsWith("/api/auth/internal/patient/")
                || path.startsWith("/api/internal/auth/")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/doc.html")
                || path.startsWith("/webjars/")
                || path.startsWith("/knife4j/")
                || path.equals("/actuator/health")
                || !path.startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        try {
            String authorization = request.getHeader("Authorization");
            if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
                writeFailure(response, ErrorCode.AUTH_REQUIRED);
                return;
            }
            String token = authorization.substring(BEARER_PREFIX.length()).trim();
            if (token.isBlank()) {
                writeFailure(response, ErrorCode.AUTH_REQUIRED);
                return;
            }

            Claims claims = jwtTokenProvider.parseClaims(token);
            Long accountId = jwtTokenProvider.getAccountId(claims);
            if (accountId == null) {
                writeFailure(response, ErrorCode.AUTH_REQUIRED);
                return;
            }

            UserAccount account = userAccountRepository.findByAccountId(accountId).orElse(null);
            if (account == null) {
                writeFailure(response, ErrorCode.AUTH_REQUIRED);
                return;
            }
            if (!account.isActive()) {
                writeFailure(response, ErrorCode.STATE_CONFLICT);
                return;
            }
            String activeRole = jwtTokenProvider.getActiveRole(claims);
            String tenant = jwtTokenProvider.getTenant(claims);
            if (!account.hasRole(activeRole) || !java.util.Objects.equals(account.getTenant(), tenant)) {
                writeFailure(response, ErrorCode.AUTH_REQUIRED);
                return;
            }
            if (jwtTokenProvider.getTokenVersion(claims) < valueOrZero(account.getTokenVersion())) {
                writeFailure(response, ErrorCode.TOKEN_REVOKED);
                return;
            }
            if (jwtTokenProvider.getPermissionsVersion(claims) < valueOrZero(account.getPermissionsVersion())) {
                writeFailure(response, ErrorCode.PERMISSION_VERSION_EXPIRED);
                return;
            }

            CurrentUserInfo currentUserInfo = new CurrentUserInfo(
                    accountId,
                    jwtTokenProvider.getActiveRole(claims),
                    jwtTokenProvider.getRoles(claims),
                    jwtTokenProvider.getPatientId(claims),
                    jwtTokenProvider.getStaffId(claims),
                    jwtTokenProvider.getDepartmentId(claims),
                    jwtTokenProvider.getProfileId(claims),
                    jwtTokenProvider.getTenant(claims),
                    jwtTokenProvider.getPermissionsVersion(claims),
                    jwtTokenProvider.getTokenVersion(claims));
            CurrentUserHolder.set(currentUserInfo);
            SecurityContextHolder.getContext()
                    .setAuthentication(new CurrentUserAuthenticationToken(currentUserInfo));
            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            writeFailure(response, ErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            writeFailure(response, ErrorCode.AUTH_REQUIRED);
        } finally {
            CurrentUserHolder.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private void writeFailure(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.failure(errorCode));
    }

    private long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }
}

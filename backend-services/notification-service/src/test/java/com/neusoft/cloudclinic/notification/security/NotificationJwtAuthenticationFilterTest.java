package com.neusoft.cloudclinic.notification.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.security.CurrentUserHolder;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.FilterChain;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationJwtAuthenticationFilterTest {

    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final NotificationJwtAuthenticationFilter filter = new NotificationJwtAuthenticationFilter(
            jwtTokenProvider, new ObjectMapper().registerModule(new JavaTimeModule()));

    @AfterEach
    void clearSecurityContext() {
        CurrentUserHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void internalDocumentationHealthAndWebSocketPathsBypassJwtParsing() throws Exception {
        String[] bypassedPaths = {
                "/api/internal/notifications/events",
                "/api/internal/notification/ops/outbox",
                "/ws/notifications",
                "/swagger-ui.html",
                "/v3/api-docs/notification-service",
                "/doc.html",
                "/webjars/swagger-ui/swagger-ui.css",
                "/knife4j/doc.html",
                "/actuator/health"
        };

        for (String path : bypassedPaths) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            request.addHeader("Authorization", "Bearer service-token");
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean called = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> called.set(true));

            assertThat(called).as(path).isTrue();
            assertThat(response.getStatus()).as(path).isEqualTo(200);
        }
        verify(jwtTokenProvider, never()).parseClaims("service-token");
    }

    @Test
    void missingAuthorizationContinuesToSpringSecurityEntryPoint() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isTrue();
        assertThat(response.getContentAsString()).isBlank();
        verify(jwtTokenProvider, never()).parseClaims(anyString());
    }

    @Test
    void blankBearerReturnsAuthRequired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        request.addHeader("Authorization", "Bearer ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(ErrorCode.AUTH_REQUIRED.httpStatus().value());
        assertThat(response.getContentAsString()).contains("AUTH_REQUIRED");
        verify(jwtTokenProvider, never()).parseClaims(anyString());
    }

    @Test
    void bearerPrefixWithoutTokenReturnsAuthRequired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        request.addHeader("Authorization", "Bearer");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(ErrorCode.AUTH_REQUIRED.httpStatus().value());
        assertThat(response.getContentAsString()).contains("AUTH_REQUIRED");
        verify(jwtTokenProvider, never()).parseClaims(anyString());
    }

    @Test
    void invalidUserJwtReturnsAuthRequired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        request.addHeader("Authorization", "Bearer broken");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        when(jwtTokenProvider.parseClaims("broken")).thenThrow(new JwtException("invalid"));

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(ErrorCode.AUTH_REQUIRED.httpStatus().value());
        assertThat(response.getContentAsString()).contains("AUTH_REQUIRED");
    }

    @Test
    void expiredUserJwtReturnsTokenExpired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        request.addHeader("Authorization", "Bearer expired");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);

        when(jwtTokenProvider.parseClaims("expired")).thenThrow(new ExpiredJwtException(null, null, "expired"));

        filter.doFilter(request, response, (req, res) -> called.set(true));

        assertThat(called).isFalse();
        assertThat(response.getStatus()).isEqualTo(ErrorCode.TOKEN_EXPIRED.httpStatus().value());
        assertThat(response.getContentAsString()).contains("TOKEN_EXPIRED");
    }

    @Test
    void validUserJwtWritesCurrentUserAndSecurityContext() throws Exception {
        Claims claims = Jwts.claims().build();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/pull");
        request.addHeader("Authorization", "Bearer access-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> {
            called.set(true);
            assertThat(CurrentUserHolder.get().getAccountId()).isEqualTo(7L);
            assertThat(CurrentUserHolder.get().getActiveRole()).isEqualTo("PATIENT");
            assertThat(CurrentUserHolder.get().getRoles()).containsExactly("PATIENT");
            assertThat(SecurityContextHolder.getContext().getAuthentication())
                    .isInstanceOf(NotificationAuthenticationToken.class)
                    .extracting(authentication -> authentication.getAuthorities().iterator().next().getAuthority())
                    .isEqualTo("ROLE_PATIENT");
        };

        when(jwtTokenProvider.parseClaims("access-token")).thenReturn(claims);
        when(jwtTokenProvider.getAccountId(claims)).thenReturn(7L);
        when(jwtTokenProvider.getActiveRole(claims)).thenReturn("PATIENT");
        when(jwtTokenProvider.getRoles(claims)).thenReturn(Set.of("PATIENT"));
        when(jwtTokenProvider.getPatientId(claims)).thenReturn(70L);
        when(jwtTokenProvider.getTenant(claims)).thenReturn("default");
        when(jwtTokenProvider.getPermissionsVersion(claims)).thenReturn(0L);
        when(jwtTokenProvider.getTokenVersion(claims)).thenReturn(0L);

        filter.doFilter(request, response, chain);

        assertThat(called).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }
}

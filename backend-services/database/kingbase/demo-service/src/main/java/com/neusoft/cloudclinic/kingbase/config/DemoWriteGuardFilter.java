package com.neusoft.cloudclinic.kingbase.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The KingbaseES demo has no user accounts; every mutating request must at least present the demo
 * write token so a random page cannot create or delete visit records against the demo database.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DemoWriteGuardFilter extends OncePerRequestFilter {

    public static final String TOKEN_HEADER = "X-Demo-Token";

    private final String writeToken;

    public DemoWriteGuardFilter(@Value("${cloudclinic.demo.write-token:kingbase-demo}") String writeToken) {
        this.writeToken = writeToken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod();
        boolean readOnly = "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method)
                || "OPTIONS".equalsIgnoreCase(method);
        if (readOnly || !request.getRequestURI().startsWith("/api/kingbase/")) {
            filterChain.doFilter(request, response);
            return;
        }
        String provided = request.getHeader(TOKEN_HEADER);
        if (provided == null || !provided.equals(writeToken)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"status\":403,\"code\":\"FORBIDDEN\",\"message\":\"缺少演示写操作令牌\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }
}

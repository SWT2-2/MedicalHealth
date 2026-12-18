package com.neusoft.cloudclinic.ai.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.security.AiJwtAuthenticationFilter;
import com.neusoft.cloudclinic.ai.security.CurrentUserHolderCleanupFilter;
import com.neusoft.cloudclinic.ai.security.JsonAuthenticationEntryPoint;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class AiSecurityConfig {

    @Bean
    public SecurityFilterChain aiSecurityFilterChain(HttpSecurity http, AiJwtAuthenticationFilter jwtFilter,
            JsonAuthenticationEntryPoint entryPoint, CurrentUserHolderCleanupFilter cleanupFilter) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/doc.html",
                                "/webjars/**", "/knife4j/**", "/actuator/health",
                                // The container re-dispatches error pages to /error. The JWT filter is a
                                // OncePerRequestFilter and the chain is stateless, so on that ERROR
                                // dispatch there is no authentication and re-authorizing would replace
                                // a real 403/404 with a misleading 401. /error exposes no business data.
                                "/error",
                                // Scraped by Prometheus over the Docker internal network only; the API
                                // gateway never routes /actuator/**, so this is not publicly reachable.
                                "/actuator/prometheus", "/api/internal/ai/**",
                                "/api/ai/stream-sessions/*/events")
                        .permitAll()
                        // The MCP transport endpoint is internal-network only, and every MCP
                        // client must present a clinician token: the tools read catalog, drug and
                        // clinical-rule data even though none of them can write to the HIS.
                        .requestMatchers("/mcp", "/mcp/**", "/sse").hasAnyRole("ADMIN", "DOCTOR", "ROOT")
                        .anyRequest().authenticated())
                .addFilterBefore(cleanupFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    public CurrentUserHolderCleanupFilter currentUserHolderCleanupFilter() {
        return new CurrentUserHolderCleanupFilter();
    }

    @Bean
    public AiJwtAuthenticationFilter aiJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
            ObjectMapper objectMapper) {
        return new AiJwtAuthenticationFilter(jwtTokenProvider, objectMapper);
    }

    @Bean
    public JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JsonAuthenticationEntryPoint(objectMapper);
    }
}
